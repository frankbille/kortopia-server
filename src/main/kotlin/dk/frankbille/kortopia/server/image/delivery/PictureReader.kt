package dk.frankbille.kortopia.server.image.delivery

import dk.frankbille.kortopia.server.delivery.LineErrorCode
import dk.frankbille.kortopia.server.delivery.LineRefusedException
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
import javax.imageio.stream.MemoryCacheImageInputStream
import kotlin.math.roundToInt

private const val WIDTH_OF_A_THUMBNAIL = 240
private const val QUALITY_OF_A_THUMBNAIL = 0.85f
private val CUT_OFF = Regex("premature|truncated|EOI", RegexOption.IGNORE_CASE)

/** Reads pictures that came from outside, so it looks before it unpacks. */
@Component
class PictureReader {

    /** A big picture takes much of the server's small memory when unpacked, so only one at a time. */
    private val unpacking = Semaphore(1)

    init {
        ImageIO.setUseCache(false)
        ImageIO.scanForPlugins() // finds the WebP reader also when started from the jar
    }

    /** What the file is, from its own first bytes and header. Nothing is unpacked. */
    fun look(content: ByteArray): Picture {
        val format = PictureFormat.find(content) ?: throw notAnImage()
        val picture = read(content, format) { reader -> Picture(format, reader.getWidth(0), reader.getHeight(0)) }
        PictureRules.checkSize(picture.width, picture.height)
        if (format == PictureFormat.WEBP) {
            WebpChecker(content).check()
        }
        return picture
    }

    /** Unpacks the whole picture, to know that it can be. Only for content that has passed [look]. */
    fun checkContent(
        content: ByteArray,
        format: PictureFormat,
    ) = unpack(content, format) {}

    /** The picture as a JPEG that is at most [WIDTH_OF_A_THUMBNAIL] wide. Only for content that has passed [look]. */
    fun makeThumbnail(
        content: ByteArray,
        format: PictureFormat,
    ): ByteArray = unpack(content, format) { writeJpeg(scaleDown(it)) }

    private fun <T> unpack(
        content: ByteArray,
        format: PictureFormat,
        work: (BufferedImage) -> T,
    ): T {
        unpacking.acquire()
        try {
            return work(read(content, format, ::readWholeImage))
        } finally {
            unpacking.release()
        }
    }

    /** The JPEG reader fills in what is missing of a cut off file, and only warns. */
    private fun readWholeImage(reader: ImageReader): BufferedImage {
        var isCutOff = false
        reader.addIIOReadWarningListener { _, warning ->
            if (CUT_OFF.containsMatchIn(warning)) {
                isCutOff = true
            }
        }
        val image = reader.read(0)
        if (isCutOff) {
            throw notAnImage()
        }
        return image
    }

    private fun <T> read(
        content: ByteArray,
        format: PictureFormat,
        work: (ImageReader) -> T,
    ): T {
        val reader = ImageIO.getImageReadersByFormatName(format.imageIoName).next()
        try {
            MemoryCacheImageInputStream(ByteArrayInputStream(content)).use { input ->
                reader.setInput(input, true, true) // without metadata, which can be packed and huge
                return work(reader)
            }
        } catch (refusal: LineRefusedException) {
            throw refusal
        } catch (_: Exception) {
            throw notAnImage() // the readers throw all kinds of things at files that are wrong
        } finally {
            reader.dispose()
        }
    }

    /** Smaller in halves, which keeps fine lines. Never larger. */
    private fun scaleDown(image: BufferedImage): BufferedImage {
        val width = minOf(image.width, WIDTH_OF_A_THUMBNAIL)
        val height = maxOf(1, (image.height.toDouble() * width / image.width).roundToInt())
        var halved = image
        while (halved.width / 2 >= width && halved.height / 2 >= height) {
            halved = draw(halved, halved.width / 2, halved.height / 2)
        }
        return draw(halved, width, height)
    }

    /** On white where the picture is transparent. */
    private fun draw(
        image: BufferedImage,
        width: Int,
        height: Int,
    ): BufferedImage {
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

    private fun writeJpeg(image: BufferedImage): ByteArray {
        val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
        val result = ByteArrayOutputStream()
        try {
            ImageIO.createImageOutputStream(result).use { output ->
                writer.output = output
                val settings =
                    writer.defaultWriteParam.apply {
                        compressionMode = ImageWriteParam.MODE_EXPLICIT
                        compressionQuality = QUALITY_OF_A_THUMBNAIL
                    }
                writer.write(null, IIOImage(image, null, null), settings)
            }
        } finally {
            writer.dispose()
        }
        return result.toByteArray()
    }
}

fun notAnImage() = LineRefusedException(LineErrorCode.NOT_AN_IMAGE, "Not a JPEG, PNG or WebP picture that can be read")
