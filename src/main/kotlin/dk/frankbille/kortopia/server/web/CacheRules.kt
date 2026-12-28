package dk.frankbille.kortopia.server.web

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/** Nothing is kept by a cache unless the answer says otherwise, as sets and pictures do. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 2)
class CacheRules : OncePerRequestFilter() {
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        response.setHeader("Cache-Control", "no-store")
        chain.doFilter(request, response)
    }
}
