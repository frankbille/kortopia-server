package dk.frankbille.kortopia.server.web

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import org.springframework.web.servlet.HandlerMapping
import java.util.concurrent.TimeUnit

private const val LONGEST_METHOD = 10

/** One line for each request. No names, addresses, keys or ids. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class RequestLogFilter : OncePerRequestFilter() {

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val startedAt = System.nanoTime()
        try {
            filterChain.doFilter(request, response)
        } finally {
            val route = request.route()
            if (!route.startsWith("/actuator")) {
                val milliseconds = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
                log.info("{} {} {} {} ms", request.method.take(LONGEST_METHOD), route, response.status, milliseconds)
            }
        }
    }

    private companion object {

        val log = LoggerFactory.getLogger(RequestLogFilter::class.java)!!
    }
}

/** The address as in the contract, `/api/v1/cards/{language}/{card}`: what somebody looks at isn't logged. */
fun HttpServletRequest.route(): String =
    getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE)
        ?.toString()
        ?: "(no such address)"
