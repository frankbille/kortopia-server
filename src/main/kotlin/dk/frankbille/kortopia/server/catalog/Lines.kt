package dk.frankbille.kortopia.server.catalog

import dk.frankbille.kortopia.server.web.ApiException
import dk.frankbille.kortopia.server.web.invalid
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.zip.GZIPInputStream
import java.util.zip.ZipException

/** One line of a delivery. [text] is missing when it was [tooLong], or isn't UTF-8. */
class Line(val number: Int, val text: String?, val tooLong: Boolean)

data class Limits(val bytes: Long = 1L shl 30, val line: Int = 256 * 1024, val lines: Int = 2_000_000)

/**
 * The body of a delivery, received whole before anything is done with it: a slow sender must not hold up others who write.
 * It is unpacked while it is read.
 */
class Delivered private constructor(private val file: Path, private val zipped: Boolean, private val limits: Limits) : AutoCloseable {
    /** The lines that aren't blank. */
    fun <T> read(work: (Sequence<Line>) -> T): T = Files.newInputStream(file).use { raw ->
        val input = if (!zipped) raw else unpacking { GZIPInputStream(raw, 64 * 1024) }
        input.use { work(lines(it, limits)) }
    }

    override fun close() {
        Files.deleteIfExists(file)
    }

    companion object {
        fun receive(request: HttpServletRequest, limits: Limits = Limits()): Delivered {
            // Anything else could be taken for a form, and read as something else than what was sent.
            if (request.contentType?.substringBefore(';')?.trim()?.lowercase() != "application/x-ndjson") {
                throw invalid("Send the lines as application/x-ndjson")
            }
            val zipped = when (request.getHeader("Content-Encoding")?.trim()?.lowercase()) {
                null, "", "identity" -> false
                "gzip" -> true
                else -> throw invalid("Only gzip is understood as Content-Encoding")
            }
            val file = Files.createTempFile("kortopia-delivery", null)
            try {
                Files.copy(request.inputStream, file, StandardCopyOption.REPLACE_EXISTING)
            } catch (e: Throwable) {
                Files.deleteIfExists(file)
                throw e
            }
            return Delivered(file, zipped, limits)
        }

        /** At once, and not as a checked exception out of the transaction that reads the lines. */
        private fun <T> unpacking(work: () -> T): T = try {
            work()
        } catch (e: ZipException) {
            throw brokenGzip()
        } catch (e: EOFException) {
            throw brokenGzip()
        }

        private fun brokenGzip() = invalid("The gzip data is broken or cut off")

        fun tooLarge(detail: String) = ApiException(HttpStatus.CONTENT_TOO_LARGE, "too_large", detail)

        /** Splits at line feeds without ever holding more of a line than allowed. */
        fun lines(input: InputStream, limits: Limits): Sequence<Line> = sequence {
            val buffer = ByteArray(64 * 1024)
            val line = ByteArrayOutputStream()
            val decoder = Charsets.UTF_8.newDecoder()
            var tooLong = false
            var number = 0
            var total = 0L

            fun add(from: Int, to: Int) {
                if (tooLong) return
                if (line.size() + to - from > limits.line) {
                    tooLong = true
                    line.reset()
                } else {
                    line.write(buffer, from, to - from)
                }
            }

            fun end(): Line? {
                if (++number > limits.lines) throw tooLarge("At most ${limits.lines} lines in a delivery")
                val text = if (tooLong) {
                    null
                } else {
                    try {
                        decoder.decode(ByteBuffer.wrap(line.toByteArray())).toString().let { if (number == 1) it.removePrefix("\uFEFF") else it }
                    } catch (e: CharacterCodingException) {
                        null
                    }
                }
                val result = if (text != null && text.isBlank()) null else Line(number, text, tooLong)
                line.reset()
                tooLong = false
                return result
            }

            while (true) {
                val count = unpacking { input.read(buffer) }
                if (count < 0) break
                total += count
                if (total > limits.bytes) throw tooLarge("At most ${limits.bytes / (1024 * 1024)} MB unpacked in a delivery")
                var start = 0
                for (i in 0 until count) {
                    if (buffer[i] == '\n'.code.toByte()) {
                        add(start, i)
                        end()?.let { yield(it) }
                        start = i + 1
                    }
                }
                add(start, count)
            }
            if (line.size() > 0 || tooLong) end()?.let { yield(it) }
        }
    }
}
