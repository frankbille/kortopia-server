package dk.frankbille.kortopia.contract.world

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.Adler32
import java.util.zip.CRC32
import javax.imageio.ImageIO

/**
 * Pictures drawn by the tests. The same drawing has the same bytes on every machine, so its checksum can be compared
 * with a kept one.
 */
object Drawings {

    /** A WebP file of 300 x 420 with squares. Java can't write one, so here it is as text. */
    val webp: ByteArray = Base64.getDecoder().decode(
        "UklGRh4BAABXRUJQVlA4TBIBAAAvK8FoAEAIyVY+RBBBBBFEEEEEEUSOzRI8gwCQBBFEEEEEEcQQQwwxYPH6PwEFXM" +
            "QlXMYVXMU1uBbX4Xoc/8V/8d93A27ETbgZt+BW3Aa3xe1wexz/xX/x33cH7sRduBv34F7cB/fF/XB/HP/Ff/Hf9wAe" +
            "xEN4GI/gUTwGj8Xj8Hgc/8V/8d/3BJ7EU3gaz+BZPAfPxfPwfBz/xX/x3/cCXsRLeBmv4FW8Bq/F6/B6HP/Ff/Hf9w" +
            "bexFt4G+/gXbwH78X78H4c/8V/8d/3AT7ER/gYn+BTfAafxefweRz/xX/x3/cFvsRX+Brf4Ft8B9/F9/B9HP/Ff/Hf" +
            "9wN+xE/4Gb/gV/wGv8Xv8Hsc/8V/8d83",
    )

    /** A PNG with a slanting pattern. Not packed, because how well a machine packs differs. */
    fun png(
        shade: Int,
        width: Int = 300,
        height: Int = 420,
    ): ByteArray {
        val rows = ByteArrayOutputStream()
        for (y in 0 until height) {
            rows.write(0)
            for (x in 0 until width) {
                rows.write(shade)
                rows.write((x + y) % 256)
                rows.write(y * 255 / height)
            }
        }
        val header = number(width) + number(height) + byteArrayOf(8, 2, 0, 0, 0)
        val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val drawing = notPacked(rows.toByteArray())
        return signature + part("IHDR", header) + part("IDAT", drawing) + part("IEND", byteArrayOf())
    }

    /** Its bytes can differ between versions of Java, so don't keep its checksum. */
    fun jpeg(shade: Int): ByteArray {
        val image = BufferedImage(100, 140, BufferedImage.TYPE_INT_RGB)
        val graphics = image.createGraphics()
        graphics.color = Color(shade, 100, 50)
        graphics.fillRect(0, 0, 100, 140)
        graphics.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(image, "jpeg", it) }.toByteArray()
    }

    fun sha256(content: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(content).toHexString()

    /** The format of zlib, with the content as it is in blocks of at most 65,535 bytes. */
    private fun notPacked(content: ByteArray): ByteArray {
        val result = ByteArrayOutputStream()
        result.writeBytes(byteArrayOf(0x78, 0x01))
        val blocks = content.asList().chunked(65_535)
        blocks.forEachIndexed { index, block ->
            result.write(if (index == blocks.lastIndex) 1 else 0)
            result.write(block.size and 0xFF)
            result.write(block.size shr 8)
            result.write(block.size.inv() and 0xFF)
            result.write(block.size.inv() shr 8 and 0xFF)
            result.writeBytes(block.toByteArray())
        }
        result.writeBytes(number(adler32(content)))
        return result.toByteArray()
    }

    private fun adler32(content: ByteArray): Int =
        Adler32().apply { update(content) }.value.toInt()

    private fun part(
        kind: String,
        content: ByteArray,
    ): ByteArray {
        val named = kind.toByteArray() + content
        val checksum = CRC32().apply { update(named) }.value.toInt()
        return number(content.size) + named + number(checksum)
    }

    private fun number(value: Int): ByteArray =
        byteArrayOf((value shr 24).toByte(), (value shr 16).toByte(), (value shr 8).toByte(), value.toByte())
}
