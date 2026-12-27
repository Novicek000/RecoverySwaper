package io.github.novicek000.recoveryswaper.core

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class ImageKind { BOOT, VENDOR_BOOT }

/**
 * The parts of an Android boot image header that decide whether an image can be a recovery.
 * Layouts: https://source.android.com/docs/core/architecture/bootloader/boot-image-header
 */
data class ImageHeader(
    val kind: ImageKind,
    val version: Int,
    val kernelSize: Long,
    val ramdiskSize: Long,
    val recoveryDtboSize: Long,
    /** Smallest file that can hold everything the header describes; padding at the very end is optional. */
    val requiredBytes: Long,
) {
    companion object {
        const val BYTES = 4096

        fun read(file: File): ImageHeader? {
            val head = file.inputStream().use { input ->
                val buffer = ByteArray(BYTES)
                var filled = 0
                while (filled < BYTES) {
                    val n = input.read(buffer, filled, BYTES - filled)
                    if (n < 0) break
                    filled += n
                }
                buffer
            }
            return parse(head)
        }

        fun parse(head: ByteArray): ImageHeader? {
            if (head.size < BYTES) return null
            val b = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
            return when (String(head, 0, 8, Charsets.ISO_8859_1)) {
                "ANDROID!" -> parseBoot(b)
                "VNDRBOOT" -> parseVendorBoot(b)
                else -> null
            }
        }

        private fun parseBoot(b: ByteBuffer): ImageHeader? {
            // Before versions existed, this field held the size of a Qualcomm device tree.
            val rawVersion = b.u32(40)
            val version = if (rawVersion <= 4) rawVersion.toInt() else 0
            if (version >= 3) {
                val kernel = b.u32(8)
                val ramdisk = b.u32(12)
                val signature = if (version >= 4) b.u32(1580) else 0
                val required = pages(4096, 1, kernel, ramdisk, signature)
                return ImageHeader(ImageKind.BOOT, version, kernel, ramdisk, 0, required)
            }
            val page = b.u32(36)
            if (!validPage(page)) return null
            val kernel = b.u32(8)
            val ramdisk = b.u32(16)
            val second = b.u32(24)
            val oldDeviceTree = if (rawVersion > 4) rawVersion else 0
            val recoveryDtbo = if (version >= 1) b.u32(1632) else 0
            val dtb = if (version >= 2) b.u32(1648) else 0
            val required = pages(page, 1, kernel, ramdisk, second, oldDeviceTree, recoveryDtbo, dtb)
            return ImageHeader(ImageKind.BOOT, version, kernel, ramdisk, recoveryDtbo, required)
        }

        private fun parseVendorBoot(b: ByteBuffer): ImageHeader? {
            val version = b.u32(8).toInt()
            val page = b.u32(12)
            if (version !in 3..4 || !validPage(page)) return null
            val ramdisk = b.u32(24)
            val headerPages = (b.u32(2096) + page - 1) / page
            val dtb = b.u32(2100)
            val table = if (version >= 4) b.u32(2112) else 0
            val bootconfig = if (version >= 4) b.u32(2124) else 0
            val required = pages(page, headerPages, ramdisk, dtb, table, bootconfig)
            return ImageHeader(ImageKind.VENDOR_BOOT, version, 0, ramdisk, 0, required)
        }

        private fun ByteBuffer.u32(at: Int): Long = getInt(at).toLong() and 0xFFFFFFFFL

        private fun validPage(size: Long) = size in 2048..65536 && size and (size - 1) == 0L

        private fun pages(page: Long, headerPages: Long, vararg sections: Long): Long =
            headerPages * page + sections.sumOf { (it + page - 1) / page * page } - (page - 1)
    }
}
