package io.github.novicek000.recoveryswaper.core

import java.io.File
import java.io.IOException
import java.io.InputStream

enum class ImageProblem { NOT_AN_IMAGE, NEEDS_VENDOR_BOOT, NEEDS_RECOVERY, NOT_SELF_CONTAINED, TRUNCATED, TOO_BIG, DUPLICATE }

enum class ImageWarning { OTHER_HEADER_VERSION, MAYBE_NOT_RECOVERY }

class BadImage(val problem: ImageProblem) : Exception(problem.name)

class NoSpace(val missingBytes: Long) : Exception("missing $missingBytes bytes")

/** [restored] tells whether the previous recovery was put back. */
class FlashFailed(val restored: Boolean, cause: Throwable) : Exception(cause.message, cause)

enum class FlashStep { CHECKING, SAVING_CURRENT, WRITING }

/** Ties the image library to the phone's partitions. */
class Swapper(
    private val partitions: Partitions,
    val library: Library,
    private val freeBytes: () -> Long,
) {
    /** The library entry that is on [partition] now, or null when the app does not know it. */
    suspend fun identify(partition: Partition, preferredId: String? = null): Entry? {
        val hashes = mutableMapOf<Long, String>()
        return library.entries
            .filter { it.size <= partition.size }
            .sortedWith(compareByDescending<Entry> { it.id == preferredId }.thenByDescending { it.size })
            .firstOrNull { entry ->
                hashes.getOrPut(entry.size) { partitions.hash(partition, entry.size) } == entry.sha256
            }
    }

    /** First start: keeps what every target holds. Returns the entry for the active partition. */
    suspend fun backUpOriginals(device: Device): Entry {
        requireSpace(device.targets.sumOf { it.size })
        val ordered = listOf(device.active) + (device.targets - device.active)
        val saved = ordered.map { it to store(it, Source.ORIGINAL) }
        val different = saved.map { it.second.sha256 }.distinct().size > 1
        if (!different) return saved.first().second
        // The slots differ, so remember which image belongs where.
        saved.forEach { (partition, entry) -> library.setSlot(entry.id, partition.slot) }
        return library.entries.first { it.id == saved.first().second.id }
    }

    /** Makes sure nothing on the targets is lost when they are overwritten. */
    suspend fun saveCurrent(device: Device): Map<Partition, Entry> = device.targets.associateWith { partition ->
        identify(partition) ?: run {
            requireSpace(partition.size)
            store(partition, Source.SAVED)
        }
    }

    private suspend fun store(partition: Partition, source: Source): Entry {
        val file = library.newFile()
        try {
            partitions.dump(partition, file)
            val sha = file.sha256()
            // A second read guards against a bad copy: this is the user's way back.
            if (partitions.hash(partition, partition.size) != sha) throw IOException("backup of ${partition.name} differs")
            library.findByHash(sha)?.let { return it }
            return library.add(file, sha, source)
        } finally {
            file.delete()
        }
    }

    /** Copies an image into the app's storage and checks it. The caller adds it to the library or deletes it. */
    fun receive(input: InputStream, device: Device): Candidate {
        val file = library.newFile()
        try {
            val limit = device.targets.minOf { it.size }
            file.outputStream().use { output ->
                val buffer = ByteArray(1 shl 16)
                var total = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > limit) throw BadImage(ImageProblem.TOO_BIG)
                    output.write(buffer, 0, n)
                }
            }
            check(file, device)
            val sha = file.sha256()
            if (library.findByHash(sha) != null) throw BadImage(ImageProblem.DUPLICATE)
            return Candidate(file, sha)
        } catch (e: Throwable) {
            file.delete()
            throw if (e is IOException && freeBytes() < 1 shl 20) NoSpace(1 shl 20) else e
        }
    }

    private fun check(file: File, device: Device): ImageHeader {
        val header = ImageHeader.read(file) ?: throw BadImage(ImageProblem.NOT_AN_IMAGE)
        when {
            header.kind != device.location.imageKind -> throw BadImage(
                if (header.kind == ImageKind.BOOT) ImageProblem.NEEDS_VENDOR_BOOT else ImageProblem.NEEDS_RECOVERY,
            )
            header.ramdiskSize == 0L -> throw BadImage(ImageProblem.NOT_AN_IMAGE)
            device.location == RecoveryLocation.RECOVERY && header.kernelSize == 0L ->
                throw BadImage(ImageProblem.NOT_SELF_CONTAINED)
            file.length() < header.requiredBytes -> throw BadImage(ImageProblem.TRUNCATED)
            device.targets.any { file.length() > it.size } -> throw BadImage(ImageProblem.TOO_BIG)
        }
        return header
    }

    /** Differences from the phone's own recovery that do not prove an image wrong, but deserve a look. */
    fun warnings(entry: Entry): Set<ImageWarning> {
        if (entry.source == Source.ORIGINAL) return emptySet()
        val original = library.entries.firstOrNull { it.source == Source.ORIGINAL } ?: return emptySet()
        val expected = ImageHeader.read(library.file(original)) ?: return emptySet()
        val actual = ImageHeader.read(library.file(entry)) ?: return emptySet()
        return buildSet {
            if (expected.version != actual.version) add(ImageWarning.OTHER_HEADER_VERSION)
            if (expected.recoveryDtboSize > 0 && actual.recoveryDtboSize == 0L) add(ImageWarning.MAYBE_NOT_RECOVERY)
        }
    }

    suspend fun flash(entry: Entry, device: Device, onStep: (FlashStep) -> Unit) {
        check(device.location.flashable) { "flashing is blocked for ${device.location}" }
        onStep(FlashStep.CHECKING)
        val plan = device.targets.associateWith { partition -> imageFor(entry, partition) }
        plan.values.distinct().forEach { image ->
            val file = library.file(image)
            // The phone's own backup is trusted as it is; everything else must still look right.
            if (image.source != Source.ORIGINAL) check(file, device)
            if (file.sha256() != image.sha256) throw IOException("stored image is damaged")
        }

        onStep(FlashStep.SAVING_CURRENT)
        val previous = saveCurrent(device)

        onStep(FlashStep.WRITING)
        val touched = mutableListOf<Partition>()
        try {
            plan.forEach { (partition, image) ->
                touched += partition
                partitions.write(partition, library.file(image), image.sha256)
            }
        } catch (e: Exception) {
            val restored = touched.all { partition ->
                val image = previous.getValue(partition)
                runCatching { partitions.write(partition, library.file(image), image.sha256) }.isSuccess
            }
            throw FlashFailed(restored, e)
        }
    }

    /** Originals that belong to one slot go back to that slot. */
    private fun imageFor(entry: Entry, partition: Partition): Entry {
        if (entry.source != Source.ORIGINAL || entry.slot == null) return entry
        return library.entries.find { it.source == Source.ORIGINAL && it.slot == partition.slot } ?: entry
    }

    private fun requireSpace(bytes: Long) {
        val missing = bytes + SPARE_BYTES - freeBytes()
        if (missing > 0) throw NoSpace(missing)
    }

    data class Candidate(val file: File, val sha256: String)

    private companion object {
        const val SPARE_BYTES = 32L shl 20
    }
}
