package dk.frankbille.kortopia.server.catalog.images

import dk.frankbille.kortopia.server.catalog.Refuse
import org.springframework.stereotype.Component
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.Semaphore
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageReader
import javax.imageio.ImageWriteParam
import javax.imageio.event.IIOReadWarningListener
import javax.imageio.stream.MemoryCacheImageInputStream
import kotlin.math.max
import kotlin.math.roundToInt

enum class Format(val contentType: String, val imageIoName: String) {
    JPEG("image/jpeg", "jpeg"), PNG("image/png", "png"), WEBP("image/webp", "webp"),
}

class Picture(val format: Format, val width: Int, val height: Int)

/** Reads pictures that came from outside, so it looks before it unpacks. */
@Component
class Pictures {
    // A big picture takes much of the server's small memory when unpacked, so only one at a time.
    private val unpacking = Semaphore(1)

    init {
        ImageIO.setUseCache(false)
        ImageIO.scanForPlugins() // finds the WebP reader also when started from the jar
    }

    /** What the file is, from its own first bytes and header. Nothing is unpacked. */
    fun look(content: ByteArray): Picture {
        val format = format(content) ?: throw notAnImage()
        val picture = read(content, format) { reader -> Picture(format, reader.getWidth(0), reader.getHeight(0)) }
        checkSize(picture.width, picture.height)
        if (format == Format.WEBP) checkWebp(content)
        return picture
    }

    /**
     * Unpacks the whole picture, to know that it can be. With [thumbnail] it also gives a JPEG that is at most [THUMBNAIL] wide.
     * Only for content that has passed [look].
     */
    fun unpack(content: ByteArray, format: Format, thumbnail: Boolean): ByteArray? {
        unpacking.acquire()
        try {
            val image = read(content, format) { reader ->
                // The JPEG reader fills in what is missing of a cut off file, and only warns.
                var cutOff = false
                reader.addIIOReadWarningListener(
                    IIOReadWarningListener { _, warning ->
                        if (CUT_OFF.containsMatchIn(warning)) cutOff = true
                    },
                )
                reader.read(0).also { if (cutOff) throw notAnImage() }
            }
            return if (thumbnail) jpeg(scaled(image)) else null
        } finally {
            unpacking.release()
        }
    }

    private fun <T> read(content: ByteArray, format: Format, work: (ImageReader) -> T): T {
        val reader = ImageIO.getImageReadersByFormatName(format.imageIoName).next()
        try {
            MemoryCacheImageInputStream(ByteArrayInputStream(content)).use { input ->
                reader.setInput(input, true, true) // without metadata, which can be packed and huge
                return work(reader)
            }
        } catch (e: Refuse) {
            throw e
        } catch (e: Exception) {
            throw notAnImage() // the readers throw all kinds of things at files that are wrong
        } finally {
            reader.dispose()
        }
    }

    private fun format(content: ByteArray): Format? {
        fun has(at: Int, vararg bytes: Int) = content.size >= at + bytes.size && bytes.indices.all { content[at + it] == bytes[it].toByte() }
        return when {
            has(0, 0xFF, 0xD8, 0xFF) -> Format.JPEG
            has(0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> Format.PNG
            has(0, 0x52, 0x49, 0x46, 0x46) && has(8, 0x57, 0x45, 0x42, 0x50) -> Format.WEBP
            else -> null
        }
    }

    private fun checkSize(width: Int, height: Int) {
        if (width !in SMALLEST..LARGEST || height !in SMALLEST..LARGEST) {
            throw Refuse("invalid", "A picture is from ${SMALLEST}x$SMALLEST to ${LARGEST}x$LARGEST")
        }
    }

    /**
     * A WebP file can say one size at the start and hold a picture of another, which would be unpacked in full. So each part's own size
     * is checked too, and a file that is shorter than it says is cut off.
     */
    private fun checkWebp(content: ByteArray) {
        fun number(at: Int, bytes: Int): Long {
            if (at + bytes > content.size) throw notAnImage()
            return (0 until bytes).fold(0L) { sum, i -> sum or ((content[at + i].toLong() and 0xFF) shl (8 * i)) }
        }

        val end = number(4, 4) + 8
        if (end > content.size) throw notAnImage()
        var at = 12
        while (at + 8 <= end) {
            val kind = String(content, at, 4, Charsets.ISO_8859_1)
            val length = number(at + 4, 4)
            if (length > end - at - 8) throw notAnImage()
            val data = at + 8
            when (kind) {
                "VP8 " -> checkSize((number(data + 6, 2) and 0x3FFF).toInt(), (number(data + 8, 2) and 0x3FFF).toInt())
                "VP8L" -> {
                    val bits = number(data + 1, 4)
                    checkSize((bits and 0x3FFF).toInt() + 1, ((bits shr 14) and 0x3FFF).toInt() + 1)
                }
                "ANIM", "ANMF" -> throw Refuse("invalid", "A picture can't be animated")
            }
            at = data + length.toInt() + (length.toInt() and 1)
        }
    }

    /** Smaller in halves, which keeps fine lines, and on white where the picture is transparent. Never larger. */
    private fun scaled(image: BufferedImage): BufferedImage {
        val width = minOf(image.width, THUMBNAIL)
        val height = max(1, (image.height.toDouble() * width / image.width).roundToInt())
        var from = image
        while (from.width / 2 >= width && from.height / 2 >= height) from = draw(from, from.width / 2, from.height / 2)
        return draw(from, width, height)
    }

    private fun draw(image: BufferedImage, width: Int, height: Int): BufferedImage {
        val result = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val graphics = result.createGraphics()
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            graphics.drawImage(image, 0, 0, width, height, Color.WHITE, null)
        } finally {
            graphics.dispose()
        }
        return result
    }

    private fun jpeg(image: BufferedImage): ByteArray {
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val result = ByteArrayOutputStream()
        try {
            ImageIO.createImageOutputStream(result).use { output ->
                writer.output = output
                val settings = writer.defaultWriteParam.apply {
                    compressionMode = ImageWriteParam.MODE_EXPLICIT
                    compressionQuality = 0.85f
                }
                writer.write(null, IIOImage(image, null, null), settings)
            }
        } finally {
            writer.dispose()
        }
        return result.toByteArray()
    }

    private fun notAnImage() = Refuse("not_an_image", "Not a JPEG, PNG or WebP picture that can be read")

    companion object {
        const val THUMBNAIL = 240
        const val SMALLEST = 16
        const val LARGEST = 3000
        private val CUT_OFF = Regex("premature|truncated|EOI", RegexOption.IGNORE_CASE)
    }
}
