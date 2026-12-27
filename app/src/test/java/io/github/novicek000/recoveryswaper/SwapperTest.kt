package io.github.novicek000.recoveryswaper

import io.github.novicek000.recoveryswaper.core.BadImage
import io.github.novicek000.recoveryswaper.core.Device
import io.github.novicek000.recoveryswaper.core.FlashFailed
import io.github.novicek000.recoveryswaper.core.ImageProblem
import io.github.novicek000.recoveryswaper.core.ImageWarning
import io.github.novicek000.recoveryswaper.core.Library
import io.github.novicek000.recoveryswaper.core.NoSpace
import io.github.novicek000.recoveryswaper.core.Partitions
import io.github.novicek000.recoveryswaper.core.ProcessShell
import io.github.novicek000.recoveryswaper.core.RecoveryLocation
import io.github.novicek000.recoveryswaper.core.Shell
import io.github.novicek000.recoveryswaper.core.ShellResult
import io.github.novicek000.recoveryswaper.core.Source
import io.github.novicek000.recoveryswaper.core.Swapper
import io.github.novicek000.recoveryswaper.core.sha256
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val MB = 1024 * 1024

/** Runs the real shell scripts against ordinary files that stand in for partitions. */
@RunWith(RobolectricTestRunner::class)
class SwapperTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var byName: File
    private lateinit var storage: File
    private var free = 1L shl 40
    private val shell = FaultyShell()

    @Before
    fun setUp() {
        byName = temp.newFolder("by-name")
        storage = temp.newFolder("recoveries")
    }

    private fun partitions() = Partitions(shell, temp.root.resolve("scratch"), byName.path)

    private fun swapper() = Swapper(partitions(), Library(storage)) { free }

    private fun detect(): Device = runBlocking { partitions().detect()!! }

    private fun partition(name: String, content: ByteArray, size: Int = 2 * MB) =
        byName.resolve(name).apply { writeBytes(content.copyOf(size)) }

    @Test
    fun `finds a single recovery partition and prefers it`() {
        partition("recovery", bootImage(1))
        partition("boot", bootImage(2))
        val device = detect()
        assertEquals(RecoveryLocation.RECOVERY, device.location)
        assertEquals(listOf("recovery"), device.targets.map { it.name })
        assertEquals(2L * MB, device.active.size)
    }

    @Test
    fun `finds both slots`() {
        partition("recovery_a", bootImage(1))
        partition("recovery_b", bootImage(2))
        partition("vendor_boot_a", vendorBoot(4))
        val device = detect()
        assertEquals(RecoveryLocation.RECOVERY_AB, device.location)
        assertEquals(2, device.targets.size)
    }

    @Test
    fun `uses vendor_boot only when its header can carry recovery`() {
        partition("boot", bootImage(1))
        partition("vendor_boot", vendorBoot(4))
        assertEquals(RecoveryLocation.VENDOR_BOOT, detect().location)
        partition("vendor_boot", vendorBoot(3))
        assertEquals(RecoveryLocation.BOOT, detect().location)
        assertFalse(detect().location.flashable)
    }

    @Test
    fun `reports nothing when no partition is known`() {
        assertNull(runBlocking { partitions().detect() })
    }

    @Test
    fun `backs up, imports, flashes and restores`() = runBlocking {
        val original = bootImage(1).copyOf(2 * MB)
        val file = partition("recovery", original)
        val device = detect()
        val swapper = swapper()

        val backup = swapper.backUpOriginals(device)
        assertEquals(Source.ORIGINAL, backup.source)
        assertArrayEquals(original, swapper.library.file(backup).readBytes())

        val twrp = bootImage(7)
        val candidate = swapper.receive(twrp.inputStream(), device)
        val entry = swapper.library.add(candidate.file, candidate.sha256, Source.IMPORTED, "TWRP")
        swapper.flash(entry, device) {}
        assertArrayEquals(twrp, file.readBytes().copyOf(twrp.size))
        assertEquals(2 * MB, file.length().toInt())
        assertEquals(entry.id, swapper.identify(device.active)?.id)
        assertEquals("nothing new had to be saved", 2, swapper.library.entries.size)

        swapper.flash(backup, device) {}
        assertArrayEquals(original, file.readBytes())

        assertEquals(swapper.library.entries, Library(storage).entries)
    }

    @Test
    fun `saves an unknown recovery before overwriting it`() = runBlocking {
        val file = partition("recovery", bootImage(1))
        val device = detect()
        val swapper = swapper()
        val backup = swapper.backUpOriginals(device)
        val stranger = bootImage(9).copyOf(2 * MB)
        file.writeBytes(stranger)
        assertNull(swapper.identify(device.active))

        swapper.flash(backup, device) {}
        val saved = swapper.library.entries.single { it.source == Source.SAVED }
        assertArrayEquals(stranger, swapper.library.file(saved).readBytes())
    }

    @Test
    fun `puts the old recovery back when a write goes wrong`() = runBlocking {
        val original = bootImage(1).copyOf(2 * MB)
        val file = partition("recovery", original)
        val device = detect()
        val swapper = swapper()
        swapper.backUpOriginals(device)
        val candidate = swapper.receive(bootImage(7).inputStream(), device)
        val entry = swapper.library.add(candidate.file, candidate.sha256, Source.IMPORTED, "TWRP")

        shell.corruptNextWrites = 1
        val failure = assertThrows(FlashFailed::class.java) { runBlocking { swapper.flash(entry, device) {} } }
        assertTrue(failure.restored)
        assertArrayEquals(original, file.readBytes())

        shell.corruptNextWrites = 2
        val worse = assertThrows(FlashFailed::class.java) { runBlocking { swapper.flash(entry, device) {} } }
        assertFalse(worse.restored)
    }

    @Test
    fun `never flashes where recovery shares the boot partition`() = runBlocking {
        val content = bootImage(1).copyOf(2 * MB)
        val file = partition("boot", content)
        val device = detect()
        val swapper = swapper()
        val backup = swapper.backUpOriginals(device)
        assertThrows(IllegalStateException::class.java) { runBlocking { swapper.flash(backup, device) {} } }
        assertArrayEquals(content, file.readBytes())
    }

    @Test
    fun `different slots get their own originals back`() = runBlocking {
        val a = bootImage(1).copyOf(2 * MB)
        val b = bootImage(2).copyOf(2 * MB)
        val fileA = partition("recovery_a", a)
        val fileB = partition("recovery_b", b)
        val device = detect()
        val swapper = swapper()
        val backup = swapper.backUpOriginals(device)
        assertEquals(setOf("_a", "_b"), swapper.library.entries.map { it.slot }.toSet())

        val candidate = swapper.receive(bootImage(7).inputStream(), device)
        swapper.flash(swapper.library.add(candidate.file, candidate.sha256, Source.IMPORTED, "TWRP"), device) {}
        assertArrayEquals(fileA.readBytes().copyOf(MB), fileB.readBytes().copyOf(MB))

        swapper.flash(backup, device) {}
        assertArrayEquals(a, fileA.readBytes())
        assertArrayEquals(b, fileB.readBytes())
    }

    @Test
    fun `equal slots share one original`() = runBlocking {
        partition("recovery_a", bootImage(1))
        partition("recovery_b", bootImage(1))
        val swapper = swapper()
        assertNull(swapper.backUpOriginals(detect()).slot)
        assertEquals(1, swapper.library.entries.size)
    }

    @Test
    fun `refuses unsuitable files and leaves nothing behind`() = runBlocking {
        partition("recovery", bootImage(1))
        val device = detect()
        val swapper = swapper()
        swapper.backUpOriginals(device)
        fun problem(bytes: ByteArray) =
            assertThrows(BadImage::class.java) { swapper.receive(bytes.inputStream(), device) }.problem

        assertEquals(ImageProblem.NOT_AN_IMAGE, problem(ByteArray(0)))
        assertEquals(ImageProblem.NOT_AN_IMAGE, problem(Random(1).nextBytes(MB)))
        assertEquals(ImageProblem.NOT_AN_IMAGE, problem(bootImage(3, ramdisk = 0)))
        assertEquals(ImageProblem.NOT_SELF_CONTAINED, problem(bootImage(3, kernel = 0)))
        assertEquals(ImageProblem.NEEDS_RECOVERY, problem(vendorBoot(4)))
        assertEquals(ImageProblem.TRUNCATED, problem(bootImage(3).copyOf(MB / 2)))
        assertEquals(ImageProblem.TOO_BIG, problem(bootImage(3).copyOf(3 * MB)))
        assertEquals(ImageProblem.DUPLICATE, problem(bootImage(1).copyOf(2 * MB)))
        assertEquals(setOf("index.json", "${swapper.library.entries.single().id}.img"), storage.list()!!.toSet())
    }

    @Test
    fun `asks for vendor_boot images where recovery lives there`() = runBlocking {
        partition("boot", bootImage(1))
        val file = partition("vendor_boot", vendorBoot(4))
        val device = detect()
        val swapper = swapper()
        swapper.backUpOriginals(device)
        val failure = assertThrows(BadImage::class.java) { swapper.receive(bootImage(2).inputStream(), device) }
        assertEquals(ImageProblem.NEEDS_VENDOR_BOOT, failure.problem)

        val image = vendorBoot(4, seed = 5)
        val candidate = swapper.receive(image.inputStream(), device)
        swapper.flash(swapper.library.add(candidate.file, candidate.sha256, Source.IMPORTED, "x"), device) {}
        assertArrayEquals(image, file.readBytes().copyOf(image.size))
    }

    @Test
    fun `warns about another header version and a missing dtbo`() = runBlocking {
        partition("recovery", bootImage(1, version = 2, recoveryDtbo = 4096))
        val device = detect()
        val swapper = swapper()
        swapper.backUpOriginals(device)
        fun warnings(image: ByteArray): Set<ImageWarning> {
            val candidate = swapper.receive(image.inputStream(), device)
            return swapper.warnings(swapper.library.add(candidate.file, candidate.sha256, Source.IMPORTED, "x"))
        }
        assertEquals(emptySet<ImageWarning>(), warnings(bootImage(2, version = 2, recoveryDtbo = 4096)))
        assertEquals(setOf(ImageWarning.MAYBE_NOT_RECOVERY), warnings(bootImage(3, version = 2)))
        assertEquals(ImageWarning.entries.toSet(), warnings(bootImage(4, version = 0)))
    }

    @Test
    fun `does not start a backup without room for it`() {
        partition("recovery", bootImage(1))
        free = MB.toLong()
        val swapper = swapper()
        assertThrows(NoSpace::class.java) { runBlocking { swapper.backUpOriginals(detect()) } }
        assertTrue(swapper.library.entries.isEmpty())
    }

    @Test
    fun `refuses a stored image that was damaged`() = runBlocking {
        val original = bootImage(1).copyOf(2 * MB)
        val file = partition("recovery", original)
        val device = detect()
        val swapper = swapper()
        swapper.backUpOriginals(device)
        val candidate = swapper.receive(bootImage(7).inputStream(), device)
        val entry = swapper.library.add(candidate.file, candidate.sha256, Source.IMPORTED, "TWRP")
        swapper.library.file(entry).appendBytes(byteArrayOf(1))
        assertThrows(IOException::class.java) { runBlocking { swapper.flash(entry, device) {} } }
        assertArrayEquals(original, file.readBytes())
    }

    @Test
    fun `hashes in the app when the phone has no sha256sum`() = runBlocking {
        val file = partition("recovery", bootImage(1))
        shell.noSha256sum = true
        val device = detect()
        assertEquals(file.sha256(), partitions().hash(device.active, 2L * MB))
    }

    @Test
    fun `shell survives odd output and reports its end`() = runBlocking {
        val shell = ProcessShell(listOf("sh"))
        assertEquals(ShellResult(3, listOf("a", "b")), shell.run("printf 'a\\nb'; exit 3"))
        assertTrue(shell.run("cat").ok)
        assertThrows(IOException::class.java) { runBlocking { ProcessShell(listOf("false")).run("id") } }
        assertThrows(IOException::class.java) { runBlocking { ProcessShell(listOf("/no/such/su")).run("id") } }
        assertFalse(ProcessShell(listOf("/no/such/su")).hasRoot())
    }

    @Test
    fun `library forgets files that are not in its index`() {
        val library = Library(storage)
        library.newFile().writeText("cut short")
        assertNotNull(Library(storage))
        assertEquals(0, storage.list()!!.size)
    }

    private class FaultyShell : Shell {
        private val real = ProcessShell(listOf("sh"))
        var corruptNextWrites = 0
        var noSha256sum = false

        override suspend fun run(script: String): ShellResult {
            if (noSha256sum && "sha256sum" in script) return ShellResult(127, listOf("sha256sum: not found"))
            val result = real.run(script)
            if (corruptNextWrites > 0 && "dd if=" in script) {
                corruptNextWrites--
                val target = Regex("of='([^']+)'").find(script)!!.groupValues[1]
                File(target).let { it.writeBytes(it.readBytes().also { bytes -> bytes[MB / 3] = (bytes[MB / 3] + 1).toByte() }) }
            }
            return result
        }
    }

    private fun bootImage(
        seed: Int, version: Int = 2, kernel: Int = 500_000, ramdisk: Int = 400_000, recoveryDtbo: Int = 0,
    ): ByteArray {
        val bytes = Random(seed).nextBytes(MB)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("ANDROID!".toByteArray())
            putInt(8, kernel).putInt(16, ramdisk).putInt(24, 0).putInt(36, 4096).putInt(40, version)
            putInt(1632, recoveryDtbo).putInt(1648, 0)
        }
        return bytes
    }

    private fun vendorBoot(version: Int, seed: Int = 1): ByteArray {
        val bytes = Random(seed).nextBytes(MB)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("VNDRBOOT".toByteArray())
            putInt(8, version).putInt(12, 4096).putInt(24, 600_000).putInt(2096, 2128).putInt(2100, 1000)
            putInt(2112, 108).putInt(2124, 0)
        }
        return bytes
    }
}
