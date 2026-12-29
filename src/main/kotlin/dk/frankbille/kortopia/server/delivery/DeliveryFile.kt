package dk.frankbille.kortopia.server.delivery

import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.zip.GZIPInputStream

private const val BUFFER_SIZE = 64 * 1024

/**
 * The body of a delivery, received whole before anything is done with it: a slow sender must not hold up others who
 * write. It is unpacked while it is read.
 */
class DeliveryFile private constructor(
    private val path: Path,
    private val isZipped: Boolean,
) : AutoCloseable {

    fun <T> readLines(
        limits: DeliveryLimits = DeliveryLimits(),
        work: (Sequence<DeliveryLine>) -> T,
    ): T =
        Files.newInputStream(path).use { file ->
            val input = if (isZipped) DeliveryLineReader.unpack { GZIPInputStream(file, BUFFER_SIZE) } else file
            input.use { work(DeliveryLineReader(it, limits).readLines()) }
        }

    override fun close() {
        Files.deleteIfExists(path)
    }

    companion object {

        fun receive(content: DeliveredContent): DeliveryFile {
            // Anything else could be taken for a form, and read as something else than what was sent.
            if (mediaTypeOf(content) != "application/x-ndjson") {
                throw InvalidInputException("Send the lines as application/x-ndjson")
            }
            val isZipped = isZipped(content)
            val path = Files.createTempFile("kortopia-delivery", null)
            try {
                Files.copy(content.openInput(), path, StandardCopyOption.REPLACE_EXISTING)
            } catch (failure: Throwable) {
                Files.deleteIfExists(path)
                throw failure
            }
            return DeliveryFile(path, isZipped)
        }

        private fun mediaTypeOf(content: DeliveredContent): String? =
            content.contentType
                ?.substringBefore(';')
                ?.trim()
                ?.lowercase()

        private fun isZipped(content: DeliveredContent): Boolean =
            when (
                content.contentEncoding
                    ?.trim()
                    ?.lowercase()
            ) {
                null, "", "identity" -> false
                "gzip" -> true
                else -> throw InvalidInputException("Only gzip is understood as Content-Encoding")
            }
    }
}
