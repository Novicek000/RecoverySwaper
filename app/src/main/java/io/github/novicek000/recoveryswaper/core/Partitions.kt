package io.github.novicek000.recoveryswaper.core

import java.io.File
import java.io.IOException
import java.security.MessageDigest

enum class RecoveryLocation(val flashable: Boolean, val imageKind: ImageKind) {
    /** A single, self-contained recovery partition. */
    RECOVERY(true, ImageKind.BOOT),

    /** recovery_a and recovery_b. */
    RECOVERY_AB(true, ImageKind.BOOT),

    /** Recovery lives in the vendor_boot ramdisk (GKI phones). */
    VENDOR_BOOT(true, ImageKind.VENDOR_BOOT),

    /** Recovery shares the boot image with the system, so replacing it could stop the phone booting. */
    BOOT(false, ImageKind.BOOT),
}

data class Partition(val name: String, val path: String, val size: Long) {
    val slot: String?
        get() = name.takeLast(2).lowercase().takeIf { it == "_a" || it == "_b" }
}

enum class Bootloader { LOCKED, UNLOCKED, UNKNOWN }

data class Device(
    val location: RecoveryLocation,
    /** The partition the phone would start recovery from now. */
    val active: Partition,
    /** Every partition a new recovery is written to. */
    val targets: List<Partition>,
    val activeSlot: String?,
    val bootloader: Bootloader,
)

/** All reads and writes of block devices go through here. */
class Partitions(
    private val shell: Shell,
    private val scratchDir: File,
    private val searchDirs: String = DEFAULT_DIRS,
) {
    /** Null when no recovery, vendor_boot or boot partition can be found. */
    suspend fun detect(): Device? {
        val result = shell.run(
            """
            echo "slot=${'$'}(getprop ro.boot.slot_suffix)"
            echo "slotname=${'$'}(getprop ro.boot.slot)"
            echo "flash_locked=${'$'}(getprop ro.boot.flash.locked)"
            echo "verified_boot=${'$'}(getprop ro.boot.verifiedbootstate)"
            for d in $searchDirs; do
              [ -d "${'$'}d" ] || continue
              for n in $NAMES; do
                [ -e "${'$'}d/${'$'}n" ] || continue
                p=${'$'}(readlink -f "${'$'}d/${'$'}n")
                s=${'$'}(blockdev --getsize64 "${'$'}p" 2>/dev/null || wc -c < "${'$'}p")
                echo "part=${'$'}n|${'$'}p|${'$'}s"
              done
            done
            """.trimIndent(),
        )
        val values = result.lines.filter { '=' in it }.groupBy({ it.substringBefore('=') }, { it.substringAfter('=').trim() })
        val partitions = values["part"].orEmpty().mapNotNull { line ->
            val (name, path, size) = line.split('|').takeIf { it.size == 3 } ?: return@mapNotNull null
            size.trim().toLongOrNull()?.takeIf { it > 0 }?.let { Partition(name, path, it) }
        }.distinctBy { it.name.lowercase() }.associateBy { it.name.lowercase() }

        val slot = values["slot"]?.first()?.ifEmpty { null }
            ?: values["slotname"]?.first()?.ifEmpty { null }?.let { "_" + it.removePrefix("_") }
        val bootloader = when {
            values["flash_locked"]?.first() == "1" || values["verified_boot"]?.first() == "green" -> Bootloader.LOCKED
            values["flash_locked"]?.first() == "0" || values["verified_boot"]?.first() == "orange" -> Bootloader.UNLOCKED
            else -> Bootloader.UNKNOWN
        }

        fun device(location: RecoveryLocation, active: Partition, targets: List<Partition>) =
            Device(location, active, targets, slot, bootloader)

        partitions["recovery"]?.let { return device(RecoveryLocation.RECOVERY, it, listOf(it)) }

        val slots = listOfNotNull(partitions["recovery_a"], partitions["recovery_b"])
        if (slots.isNotEmpty()) {
            val active = slots.find { it.slot == slot } ?: slots.first()
            return device(RecoveryLocation.RECOVERY_AB, active, slots)
        }

        // Without a known slot there is no telling which of the two copies the phone uses.
        fun current(name: String) = partitions[name] ?: slot?.let { partitions[name + it] }

        val vendorBoot = current("vendor_boot")
        if (vendorBoot != null && header(vendorBoot)?.let { it.kind == ImageKind.VENDOR_BOOT && it.version >= 4 } == true) {
            // The other slot may hold a different system version, so it is left alone.
            return device(RecoveryLocation.VENDOR_BOOT, vendorBoot, listOf(vendorBoot))
        }
        return current("boot")?.let { device(RecoveryLocation.BOOT, it, listOf(it)) }
    }

    suspend fun header(partition: Partition): ImageHeader? = withScratch { file ->
        shell.run("head -c ${ImageHeader.BYTES} ${partition.path.shellQuoted()} > ${file.absolutePath.shellQuoted()}")
        ImageHeader.read(file)
    }

    /** SHA-256 of the first [bytes] of the partition. */
    suspend fun hash(partition: Partition, bytes: Long): String {
        val path = partition.path.shellQuoted()
        val direct = shell.run("head -c $bytes $path | sha256sum").text.substringBefore(' ')
        if (direct.length == 64 && direct != EMPTY_SHA) return direct
        // Some older phones have no sha256sum.
        return withScratch { file ->
            copyOut(partition, bytes, file)
            file.sha256()
        }
    }

    suspend fun dump(partition: Partition, file: File) = copyOut(partition, partition.size, file)

    private suspend fun copyOut(partition: Partition, bytes: Long, file: File) {
        // Creating the file here first keeps the app as its owner; root only fills it.
        file.outputStream().close()
        val result = shell.run("head -c $bytes ${partition.path.shellQuoted()} > ${file.absolutePath.shellQuoted()}")
        if (!result.ok || file.length() != bytes) throw IOException("read ${partition.name}: ${result.text}")
    }

    /** Writes [file] and reads it back. Throws when the two differ. */
    suspend fun write(partition: Partition, file: File, sha256: String) {
        val path = partition.path.shellQuoted()
        val result = shell.run(
            """
            blockdev --setrw $path 2>/dev/null
            dd if=${file.absolutePath.shellQuoted()} of=$path bs=1048576 conv=notrunc || exit 1
            sync
            blockdev --flushbufs $path 2>/dev/null
            echo 3 > /proc/sys/vm/drop_caches
            exit 0
            """.trimIndent(),
        )
        if (!result.ok) throw IOException("write ${partition.name}: ${result.text}")
        if (hash(partition, file.length()) != sha256) throw IOException("verify ${partition.name}: content differs")
    }

    private inline fun <T> withScratch(block: (File) -> T): T {
        val file = File.createTempFile("part", ".img", scratchDir.apply { mkdirs() })
        try {
            return block(file)
        } finally {
            file.delete()
        }
    }

    companion object {
        const val DEFAULT_DIRS =
            "/dev/block/by-name /dev/block/bootdevice/by-name /dev/block/platform/*/by-name /dev/block/platform/*/*/by-name"
        private const val NAMES =
            "recovery RECOVERY recovery_a recovery_b vendor_boot vendor_boot_a vendor_boot_b boot BOOT boot_a boot_b"
        private const val EMPTY_SHA = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
    }
}

fun File.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().use { input ->
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
