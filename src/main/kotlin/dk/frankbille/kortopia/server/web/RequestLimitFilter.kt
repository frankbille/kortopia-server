package dk.frankbille.kortopia.server.web

import dk.frankbille.kortopia.server.exceptions.ErrorCode
import dk.frankbille.kortopia.server.exceptions.ProblemWriter
import jakarta.servlet.FilterChain
import jakarta.servlet.ReadListener
import jakarta.servlet.ServletInputStream
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.io.IOException

private const val KILOBYTE = 1024L
private const val MEGABYTE = 1024 * KILOBYTE
private const val DELIVERY_LIMIT = 65 * MEGABYTE
private const val PORTFOLIO_LIMIT = 8 * MEGABYTE
private const val OTHER_LIMIT = 256 * KILOBYTE

/** Stops reading a request that is larger than what the address is made for. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
class RequestLimitFilter(
    private val problemWriter: ProblemWriter,
) : OncePerRequestFilter() {

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val limit = limitOf(request.requestURI)
        when {
            request.contentLengthLong > limit -> {
                refuse(
                    response,
                    HttpStatus.CONTENT_TOO_LARGE,
                    ErrorCode.TOO_LARGE,
                    "At most ${limit / KILOBYTE} KB is allowed here",
                )
            }

            // Files are written to the disk before anything else looks at them, and don't pass through LimitedInput.
            request.hasFiles() && request.requestURI != "/api/v1/ingest/images" -> {
                refuse(
                    response,
                    HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    ErrorCode.INVALID,
                    "Files can't be sent here",
                )
            }

            else -> {
                filterChain.doFilter(LimitedRequest(request, limit), response)
            }
        }
    }

    private fun limitOf(path: String): Long =
        when {
            path.startsWith("/api/v1/ingest/") -> DELIVERY_LIMIT
            path.startsWith("/api/v1/portfolio/") -> PORTFOLIO_LIMIT
            else -> OTHER_LIMIT
        }

    private fun HttpServletRequest.hasFiles(): Boolean =
        contentType
            ?.trim()
            ?.startsWith("multipart/", ignoreCase = true)
            ?: false

    private fun refuse(
        response: HttpServletResponse,
        status: HttpStatus,
        errorCode: ErrorCode,
        detail: String,
    ) {
        response.setHeader(HttpHeaders.CONNECTION, "close")
        problemWriter.write(response, status, errorCode, detail)
    }
}

class RequestTooLargeException(
    val limit: Long,
) : IOException("Larger than $limit bytes")

private class LimitedRequest(
    request: HttpServletRequest,
    limit: Long,
) : HttpServletRequestWrapper(request) {

    private val limitedInput by lazy { LimitedInput(request.inputStream, limit) }

    override fun getInputStream(): ServletInputStream = limitedInput
}

private class LimitedInput(
    private val input: ServletInputStream,
    private val limit: Long,
) : ServletInputStream() {

    private var bytesRead = 0L

    override fun read(): Int =
        input.read().also {
            if (it >= 0) {
                count(1)
            }
        }

    override fun read(
        b: ByteArray,
        off: Int,
        len: Int,
    ): Int =
        input.read(b, off, len).also {
            if (it > 0) {
                count(it)
            }
        }

    override fun isFinished() = input.isFinished

    override fun isReady() = input.isReady

    override fun setReadListener(listener: ReadListener) = input.setReadListener(listener)

    private fun count(bytes: Int) {
        bytesRead += bytes
        if (bytesRead > limit) {
            throw RequestTooLargeException(limit)
        }
    }
}
