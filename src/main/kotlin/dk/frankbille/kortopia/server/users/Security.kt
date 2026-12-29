package dk.frankbille.kortopia.server.users

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.synckey.SyncKeyService
import dk.frankbille.kortopia.server.web.problem
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.apache.catalina.valves.RemoteIpValve
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory
import org.springframework.boot.web.server.WebServerFactoryCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.dao.DataAccessException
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
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.security.web.csrf.CsrfTokenRepository
import org.springframework.security.web.csrf.DefaultCsrfToken
import org.springframework.security.web.firewall.StrictHttpFirewall
import org.springframework.security.web.savedrequest.NullRequestCache
import org.springframework.security.web.util.matcher.RequestMatcher
import org.springframework.transaction.TransactionException
import org.springframework.web.filter.OncePerRequestFilter
import tools.jackson.databind.ObjectMapper

/** What the app or the sync shows to say who it is. */
fun HttpServletRequest.key(): String? = getHeader("Authorization")?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }?.substring(7)?.trim()

/** Who may do what. All of it is here; what isn't mentioned is refused. */
@Configuration(proxyBeanMethods = false)
class Security {
    /**
     * The backoffice, for people with a browser. Only the cookie counts here: a key from the app or the sync does nothing, and the rules for the API below never
     * look at a cookie. Without a group for administrators in the settings this is for no address at all, and `/backoffice` is refused like anything unknown.
     */
    @Bean
    @Order(1)
    fun backoffice(http: HttpSecurity, settings: KortopiaProperties, sessions: BackofficeSessions, cookies: BackofficeCookies, refusal: BackofficeRefusal): SecurityFilterChain {
        val exists = settings.backofficeProviders.isNotEmpty()
        http {
            securityMatcher(RequestMatcher { exists && (it.requestURI == BACKOFFICE || it.requestURI.startsWith("$BACKOFFICE/")) })
            // Every form has a token that is made from the session's key. Thymeleaf puts it in by itself where a form has th:action.
            csrf { csrfTokenRepository = TokenOfSession(cookies) }
            sessionManagement { sessionCreationPolicy = SessionCreationPolicy.STATELESS }
            formLogin { disable() }
            httpBasic { disable() }
            logout { disable() }
            requestCache { requestCache = NullRequestCache() }
            headers {
                // Nothing from other sites, no scripts at all, and in nobody's frame.
                contentSecurityPolicy {
                    policyDirectives = "default-src 'none'; style-src 'self'; img-src 'self'; form-action 'self'; base-uri 'none'; frame-ancestors 'none'"
                }
                referrerPolicy { }
                cacheControl { disable() } // see NoStoreFilter
            }
            addFilterBefore<AnonymousAuthenticationFilter>(CookieFilter(sessions, cookies))
            exceptionHandling {
                authenticationEntryPoint = { request, response, _ ->
                    val before = cookies.session.read(request) != null
                    if (before) response.addHeader("Set-Cookie", cookies.session.clear())
                    response.status = HttpStatus.SEE_OTHER.value()
                    response.setHeader("Location", signInPage(if (before) SignInProblem.ENDED else null).toString())
                }
                accessDeniedHandler = { _, response, _ -> refusal.write(response) }
            }
            authorizeHttpRequests {
                authorize(HttpMethod.GET, "$BACKOFFICE/sign-in", permitAll)
                authorize(HttpMethod.GET, "$BACKOFFICE/sign-in/{provider}", permitAll)
                authorize(HttpMethod.GET, "$BACKOFFICE/style.css", permitAll)
                authorize("$BACKOFFICE/**", hasAuthority(BACKOFFICE_ADMINISTRATOR))
                authorize(anyRequest, denyAll)
            }
        }
        return http.build()
    }

    @Bean
    @Order(2)
    fun rules(http: HttpSecurity, settings: KortopiaProperties, sessions: Sessions, refreshes: Refreshes, syncKeyService: SyncKeyService, json: ObjectMapper): SecurityFilterChain {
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
                cacheControl { disable() } // the answers say so themselves, see NoStoreFilter
            }
            addFilterBefore<AnonymousAuthenticationFilter>(KeyFilter(sessions, refreshes, syncKeyService, json))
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
    fun proxy(settings: KortopiaProperties) = WebServerFactoryCustomizer<TomcatServletWebServerFactory> { server ->
        if (settings.trustProxy) {
            server.addEngineValves(RemoteIpValve().apply { remoteIpHeader = "X-Forwarded-For"; protocolHeader = "X-Forwarded-Proto" })
        }
    }

    /** Not a bean: Spring Boot would also run it outside the rules above. */
    private class KeyFilter(private val sessions: Sessions, private val refreshes: Refreshes, private val syncKeyService: SyncKeyService, private val json: ObjectMapper) : OncePerRequestFilter() {
        override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
            val key = request.key()
            val found = try {
                who(key)
            } catch (error: RuntimeException) {
                if (error !is DataAccessException && error !is TransactionException) throw error
                // Not a 401: the app would think that it is signed out.
                return response.problem(json, HttpStatus.SERVICE_UNAVAILABLE, "unavailable", "The database can't be reached right now")
            }
            found?.let { (who, may) ->
                SecurityContextHolder.setContext(
                    SecurityContextHolder.createEmptyContext().apply {
                        authentication = PreAuthenticatedAuthenticationToken(who, null, AuthorityUtils.createAuthorityList(*may))
                    },
                )
            }
            chain.doFilter(request, response) // cleared by Spring Security's own filter afterwards
        }

        private fun who(key: String?): Pair<Any, Array<String>>? =
            when {
                key == null || key.length > 100 -> null
                key.startsWith(Keys.SESSION) -> sessions.find(key)?.also { refreshes.inUse(it, key) }?.let { it to if (it.administrator) arrayOf(USER, ADMINISTRATOR) else arrayOf(USER) }
                key.startsWith(Keys.SYNC) -> syncKeyService.authenticate(key)?.let { it to arrayOf(SYNC) }
                else -> null
            }
    }

    private class CookieFilter(private val sessions: BackofficeSessions, private val cookies: BackofficeCookies) : OncePerRequestFilter() {
        override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
            cookies.session.read(request)?.let(sessions::find)?.let { who ->
                SecurityContextHolder.setContext(
                    SecurityContextHolder.createEmptyContext().apply {
                        authentication = PreAuthenticatedAuthenticationToken(who, null, AuthorityUtils.createAuthorityList(BACKOFFICE_ADMINISTRATOR))
                    },
                )
            }
            chain.doFilter(request, response)
        }
    }

    /** Nothing is stored: only somebody who has the session's key can work the token out, and another site has neither. */
    private class TokenOfSession(private val cookies: BackofficeCookies) : CsrfTokenRepository {
        override fun loadToken(request: HttpServletRequest): CsrfToken? = cookies.session.read(request)?.let { token(Keys.hash("form token of $it")) }

        /** Without a session: one that nobody can know, so nothing is let through. */
        override fun generateToken(request: HttpServletRequest): CsrfToken = token(Keys.new())
        override fun saveToken(token: CsrfToken?, request: HttpServletRequest, response: HttpServletResponse) {}

        private fun token(value: String) = DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", value)
    }

    companion object {
        const val BACKOFFICE_ADMINISTRATOR = "BACKOFFICE_ADMINISTRATOR"
        const val USER = "USER"
        const val ADMINISTRATOR = "ADMINISTRATOR"
        const val SYNC = "SYNC"
    }
}
