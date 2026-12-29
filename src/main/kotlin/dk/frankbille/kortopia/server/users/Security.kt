package dk.frankbille.kortopia.server.users

import dk.frankbille.kortopia.server.Settings
import dk.frankbille.kortopia.server.web.problem
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.apache.catalina.valves.RemoteIpValve
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory
import org.springframework.boot.web.server.WebServerFactoryCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.invoke
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.core.authority.AuthorityUtils
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken
import org.springframework.security.web.savedrequest.NullRequestCache
import org.springframework.security.web.firewall.StrictHttpFirewall
import org.springframework.web.filter.OncePerRequestFilter
import tools.jackson.databind.ObjectMapper

/** Who may do what. All of it is here; what isn't mentioned is refused. */
@Configuration(proxyBeanMethods = false)
class Security {
    @Bean
    fun rules(http: HttpSecurity, settings: Settings, sessions: Sessions, keys: SyncKeys, json: ObjectMapper): SecurityFilterChain {
        http {
            // The key is sent by the app itself and never by a browser on its own, so there is nothing to forge.
            csrf { disable() }
            sessionManagement { sessionCreationPolicy = SessionCreationPolicy.STATELESS }
            formLogin { disable() }
            httpBasic { disable() }
            logout { disable() }
            requestCache { requestCache = NullRequestCache() }
            headers {
                contentSecurityPolicy { policyDirectives = "default-src 'none'; frame-ancestors 'none'; sandbox" }
                referrerPolicy { }
                cacheControl { disable() } // the answers say so themselves, see CacheRules
            }
            addFilterBefore<AnonymousAuthenticationFilter>(KeyFilter(sessions, keys))
            exceptionHandling {
                authenticationEntryPoint = { _, response, _ ->
                    response.setHeader("WWW-Authenticate", "Bearer")
                    response.problem(json, HttpStatus.UNAUTHORIZED, "not_signed_in", "Sign in first")
                }
                accessDeniedHandler = { _, response, _ -> response.problem(json, HttpStatus.FORBIDDEN, "not_allowed", "This key can't be used for that") }
            }
            authorizeHttpRequests {
                authorize(HttpMethod.GET, "/actuator/health/**", permitAll)
                authorize(HttpMethod.GET, "/api/v1/server", permitAll)
                authorize("/api/v1/auth/renew", hasAuthority(USER))
                authorize("/api/v1/auth/sign-out", hasAuthority(USER))
                authorize("/api/v1/auth/**", permitAll)
                authorize("/api/v1/me/**", hasAuthority(USER))
                authorize("/api/v1/portfolio/**", hasAuthority(USER))
                authorize("/api/v1/admin/**", hasAuthority(ADMINISTRATOR))
                authorize("/api/v1/ingest/**", hasAuthority(SYNC))
                for (catalog in listOf("changes", "sets", "cards", "prices", "rates", "images")) {
                    if (settings.publicCatalog) authorize("/api/v1/$catalog/**", permitAll) else authorize("/api/v1/$catalog/**", hasAuthority(USER))
                }
                authorize(anyRequest, denyAll)
            }
        }
        return http.build()
    }

    /** A card id may have a "%" in it, which is "%25" in an address. No id is ever part of a file's name. */
    @Bean
    fun firewall() = StrictHttpFirewall().apply { setAllowUrlEncodedPercent(true) }

    /** The proxy says who is really asking and that it was https. Anybody else could say so too, hence the setting. */
    @Bean
    fun proxy(settings: Settings) = WebServerFactoryCustomizer<TomcatServletWebServerFactory> { server ->
        if (settings.trustProxy) {
            server.addEngineValves(RemoteIpValve().apply { remoteIpHeader = "X-Forwarded-For"; protocolHeader = "X-Forwarded-Proto" })
        }
    }

    /** Not a bean: Spring Boot would also run it outside the rules above. */
    private class KeyFilter(private val sessions: Sessions, private val keys: SyncKeys) : OncePerRequestFilter() {
        override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
            val key = request.getHeader("Authorization")?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }?.substring(7)?.trim()
            when {
                key == null || key.length > 100 -> null
                key.startsWith(Keys.SESSION) -> sessions.find(key)?.let { it to if (it.administrator) arrayOf(USER, ADMINISTRATOR) else arrayOf(USER) }
                key.startsWith(Keys.SYNC) && keys.isKnown(key) -> "sync" to arrayOf(SYNC)
                else -> null
            }?.let { (who, may) ->
                SecurityContextHolder.setContext(
                    SecurityContextHolder.createEmptyContext().apply {
                        authentication = PreAuthenticatedAuthenticationToken(who, null, AuthorityUtils.createAuthorityList(*may))
                    },
                )
            }
            chain.doFilter(request, response) // cleared by Spring Security's own filter afterwards
        }
    }

    companion object {
        const val USER = "USER"
        const val ADMINISTRATOR = "ADMINISTRATOR"
        const val SYNC = "SYNC"
    }
}
