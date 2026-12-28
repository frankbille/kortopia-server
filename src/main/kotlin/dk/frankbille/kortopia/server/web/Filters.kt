package dk.frankbille.kortopia.server.web

import jakarta.servlet.FilterChain
import jakarta.servlet.ReadListener
import jakarta.servlet.ServletInputStream
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletRequestWrapper
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import org.springframework.web.servlet.HandlerMapping
import tools.jackson.databind.ObjectMapper
import java.io.IOException

/** The address as it is in the contract, `/api/v1/cards/{language}/{card}`: what somebody looks at isn't logged. */
fun HttpServletRequest.route(): String = getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)?.toString() ?: "(no such address)"

/** One line for each request. No names, addresses, keys or ids. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class RequestLog : OncePerRequestFilter() {
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val start = System.nanoTime()
        try {
            chain.doFilter(request, response)
        } finally {
            val route = request.route()
            if (!route.startsWith("/actuator")) {
                log.info("{} {} {} {} ms", request.method.take(10), route, response.status, (System.nanoTime() - start) / 1_000_000)
            }
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(RequestLog::class.java)!!
    }
}

class TooLarge(val limit: Long) : IOException("Larger than $limit bytes")

/** Stops reading a request that is larger than what the address is made for. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
class RequestLimits(private val json: ObjectMapper) : OncePerRequestFilter() {
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val limit = limit(request.requestURI)
        if (request.contentLengthLong > limit) {
            response.setHeader("Connection", "close")
            return response.problem(json, HttpStatus.CONTENT_TOO_LARGE, "too_large", "At most ${limit / 1024} KB is allowed here")
        }
        // Files are written to the disk before anything else looks at them, and don't pass through the stream below.
        val files = request.contentType?.trim()?.startsWith("multipart/", ignoreCase = true) == true
        if (files && request.requestURI != "/api/v1/ingest/images") {
            response.setHeader("Connection", "close")
            return response.problem(json, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "invalid", "Files can't be sent here")
        }
        chain.doFilter(object : HttpServletRequestWrapper(request) {
            private val limited by lazy { Limited(request.inputStream, limit) }
            override fun getInputStream(): ServletInputStream = limited
        }, response)
    }

    private fun limit(path: String): Long = when {
        path.startsWith("/api/v1/ingest/") -> DELIVERY
        path.startsWith("/api/v1/portfolio/") -> PORTFOLIO
        else -> OTHER
    }

    private class Limited(private val input: ServletInputStream, private val limit: Long) : ServletInputStream() {
        private var count = 0L

        override fun read(): Int = input.read().also { if (it >= 0) counted(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = input.read(b, off, len).also { if (it > 0) counted(it) }
        override fun isFinished() = input.isFinished
        override fun isReady() = input.isReady
        override fun setReadListener(listener: ReadListener) = input.setReadListener(listener)

        private fun counted(bytes: Int) {
            count += bytes
            if (count > limit) throw TooLarge(limit)
        }
    }

    companion object {
        const val DELIVERY = 65L * 1024 * 1024
        const val PORTFOLIO = 8L * 1024 * 1024
        const val OTHER = 256L * 1024
    }
}
