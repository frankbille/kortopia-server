package dk.frankbille.kortopia.server.delivery

import dk.frankbille.kortopia.server.exceptions.ErrorCode.TOO_LARGE
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import org.springframework.http.HttpStatus
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.zip.ZipException

private const val BUFFER_SIZE = 64 * 1024
private const val BYTES_IN_A_MEGABYTE = 1024 * 1024
private const val LINE_FEED = '\n'.code.toByte()

/** A file can begin with this to say that it is UTF-8. */
private const val BYTE_ORDER_MARK = "\uFEFF"

/** Splits at line feeds without ever holding more of a line than is allowed. */
class DeliveryLineReader(
    private val input: InputStream,
    private val limits: DeliveryLimits,
) {

    private val buffer = ByteArray(BUFFER_SIZE)
    private val decoder = Charsets.UTF_8.newDecoder()
    private val line = ByteArrayOutputStream()
    private var isTooLong = false
    private var lineNumber = 0
    private var bytesRead = 0L

    /** The lines that aren't blank. It can only be read once. */
    fun readLines(): Sequence<DeliveryLine> =
        sequence {
            while (true) {
                val count = unpack { input.read(buffer) }
                if (count < 0) {
                    break
                }
                countBytes(count)
                var start = 0
                for (index in 0 until count) {
                    if (buffer[index] == LINE_FEED) {
                        append(start, index)
                        endLine()?.let { yield(it) }
                        start = index + 1
                    }
                }
                append(start, count)
            }
            if (line.size() > 0 || isTooLong) {
                endLine()?.let { yield(it) }
            }
        }

    private fun countBytes(count: Int) {
        bytesRead += count
        if (bytesRead > limits.bytes) {
            throw DeliveryTooLargeException("At most ${limits.bytes / BYTES_IN_A_MEGABYTE} MB unpacked in a delivery")
        }
    }

    private fun append(
        from: Int,
        to: Int,
    ) {
        when {
            isTooLong -> {
                return
            }

            line.size() + to - from > limits.bytesOfALine -> {
                isTooLong = true
                line.reset()
            }

            else -> {
                line.write(buffer, from, to - from)
            }
        }
    }

    /** Null for a blank line. It is counted all the same. */
    private fun endLine(): DeliveryLine? {
        lineNumber++
        if (lineNumber > limits.lines) {
            throw DeliveryTooLargeException("At most ${limits.lines} lines in a delivery")
        }
        val text = if (isTooLong) null else decodeLine()
        val result = DeliveryLine(lineNumber, text, isTooLong)
        line.reset()
        isTooLong = false
        return result.takeUnless { text != null && text.isBlank() }
    }

    private fun decodeLine(): String? =
        try {
            val text = decoder.decode(ByteBuffer.wrap(line.toByteArray())).toString()
            if (lineNumber == 1) text.removePrefix(BYTE_ORDER_MARK) else text
        } catch (_: CharacterCodingException) {
            null
        }

    companion object {

        /** Says so at once, and not as a checked exception out of the transaction that reads the lines. */
        fun <T> unpack(work: () -> T): T =
            try {
                work()
            } catch (_: ZipException) {
                throw BrokenGzipException()
            } catch (_: EOFException) {
                throw BrokenGzipException()
            }
    }
}

class DeliveryTooLargeException(
    detail: String,
) : ErrorCodeException(detail, TOO_LARGE, HttpStatus.CONTENT_TOO_LARGE)

class BrokenGzipException : InvalidInputException("The gzip data is broken or cut off")
