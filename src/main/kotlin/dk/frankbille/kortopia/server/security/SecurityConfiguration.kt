package dk.frankbille.kortopia.server.security

import dk.frankbille.kortopia.server.exceptions.ErrorCode
import dk.frankbille.kortopia.server.exceptions.ProblemWriter
import dk.frankbille.kortopia.server.provider.MembershipCheckService
import dk.frankbille.kortopia.server.security.Authorities.ADMINISTRATOR
import dk.frankbille.kortopia.server.security.Authorities.BACKOFFICE_ADMINISTRATOR
import dk.frankbille.kortopia.server.security.Authorities.SYNC
import dk.frankbille.kortopia.server.security.Authorities.USER
import dk.frankbille.kortopia.server.session.BACKOFFICE
import dk.frankbille.kortopia.server.session.BackofficeCookies
import dk.frankbille.kortopia.server.session.BackofficeSessionService
import dk.frankbille.kortopia.server.session.BackofficeSignInProblem
import dk.frankbille.kortopia.server.session.SessionService
import dk.frankbille.kortopia.server.session.backofficeSignInPage
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.synckey.SyncKeyService
import org.apache.catalina.valves.RemoteIpValve
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory
import org.springframework.boot.web.server.WebServerFactoryCustomizer
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.invoke
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.AuthenticationEntryPoint
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter
import org.springframework.security.web.firewall.StrictHttpFirewall
import org.springframework.security.web.savedrequest.NullRequestCache
import org.springframework.security.web.util.matcher.RequestMatcher

private val CATALOG = listOf("changes", "sets", "cards", "prices", "rates", "images")

/** Who may do what. All of it is here; what isn't mentioned is refused. */
@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {

    /**
     * The backoffice, for people with a browser. Only the cookie counts here: a key from the app or the sync does
     * nothing, and the rules for the API below never look at a cookie. Without a group for administrators in the
     * settings this is for no address at all, and `/backoffice` is refused like anything unknown.
     */
    @Bean
    @Order(1)
    fun backofficeRules(
        http: HttpSecurity,
        properties: KortopiaProperties,
        backofficeSessionService: BackofficeSessionService,
        backofficeCookies: BackofficeCookies,
        backofficeRefusal: BackofficeRefusal,
    ): SecurityFilterChain {
        val hasBackoffice = properties.backofficeProviders.isNotEmpty()
        http {
            securityMatcher(
                RequestMatcher {
                    hasBackoffice && (it.requestURI == BACKOFFICE || it.requestURI.startsWith("$BACKOFFICE/"))
                },
            )
            // Every form has a token that is made from the session's key. Thymeleaf puts it in by itself where a form
            // has th:action.
            csrf { csrfTokenRepository = CsrfTokenOfSession(backofficeCookies) }
            sessionManagement { sessionCreationPolicy = SessionCreationPolicy.STATELESS }
            formLogin { disable() }
            httpBasic { disable() }
            logout { disable() }
            requestCache { requestCache = NullRequestCache() }
            headers {
                // Nothing from other sites, no scripts at all, and in nobody's frame.
                contentSecurityPolicy {
                    policyDirectives =
                        "default-src 'none'; style-src 'self'; img-src 'self'; form-action 'self'; " +
                        "base-uri 'none'; frame-ancestors 'none'"
                }
                referrerPolicy { }
                // See NoStoreFilter.
                cacheControl { disable() }
            }
            addFilterBefore<AnonymousAuthenticationFilter>(
                BackofficeAuthenticationFilter(backofficeSessionService, backofficeCookies),
            )
            exceptionHandling {
                authenticationEntryPoint = sendToBackofficeSignIn(backofficeCookies)
                accessDeniedHandler = { _, response, _ -> backofficeRefusal.write(response) }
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

    private fun sendToBackofficeSignIn(backofficeCookies: BackofficeCookies) =
        AuthenticationEntryPoint { request, response, _ ->
            val wasSignedIn = backofficeCookies.session.read(request) != null
            if (wasSignedIn) {
                response.addHeader(HttpHeaders.SET_COOKIE, backofficeCookies.session.clear())
            }
            val signInPage = backofficeSignInPage(if (wasSignedIn) BackofficeSignInProblem.ENDED else null)
            response.status = HttpStatus.SEE_OTHER.value()
            response.setHeader(HttpHeaders.LOCATION, signInPage.toString())
        }

    @Bean
    @Order(2)
    fun apiRules(
        http: HttpSecurity,
        properties: KortopiaProperties,
        sessionService: SessionService,
        membershipCheckService: MembershipCheckService,
        syncKeyService: SyncKeyService,
        problemWriter: ProblemWriter,
    ): SecurityFilterChain {
        http {
            // The key is sent by the app itself and never by a browser on its own, so there is nothing to forge.
            csrf { disable() }
            sessionManagement { sessionCreationPolicy = SessionCreationPolicy.STATELESS }
            formLogin { disable() }
            httpBasic { disable() }
            logout { disable() }
            requestCache { requestCache = NullRequestCache() }
            headers {
                contentSecurityPolicy {
                    policyDirectives = "default-src 'none'; frame-ancestors 'none'; sandbox"
                }
                referrerPolicy { }
                // The answers say so themselves, see NoStoreFilter.
                cacheControl { disable() }
            }
            addFilterBefore<AnonymousAuthenticationFilter>(
                KeyAuthenticationFilter(sessionService, membershipCheckService, syncKeyService, problemWriter),
            )
            exceptionHandling {
                authenticationEntryPoint = { _, response, _ ->
                    response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
                    problemWriter.write(
                        response,
                        HttpStatus.UNAUTHORIZED,
                        ErrorCode.NOT_SIGNED_IN,
                        "Sign in first",
                    )
                }
                accessDeniedHandler = { _, response, _ ->
                    problemWriter.write(
                        response,
                        HttpStatus.FORBIDDEN,
                        ErrorCode.NOT_ALLOWED,
                        "This key can't be used for that",
                    )
                }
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
                for (part in CATALOG) {
                    if (properties.publicCatalog) {
                        authorize("/api/v1/$part/**", permitAll)
                    } else {
                        authorize("/api/v1/$part/**", hasAuthority(USER))
                    }
                }
                authorize(anyRequest, denyAll)
            }
        }
        return http.build()
    }

    /** A card id may have a "%" in it, which is "%25" in an address. No id is ever part of a file's name. */
    @Bean
    fun firewall(): StrictHttpFirewall {
        val firewall = StrictHttpFirewall()
        firewall.setAllowUrlEncodedPercent(true)
        return firewall
    }

    /** The proxy says who is really asking and that it was https. Anybody else could say so too, hence the setting. */
    @Bean
    fun proxyCustomizer(properties: KortopiaProperties) =
        WebServerFactoryCustomizer<TomcatServletWebServerFactory> { factory ->
            if (properties.trustProxy) {
                val valve = RemoteIpValve()
                valve.remoteIpHeader = "X-Forwarded-For"
                valve.protocolHeader = "X-Forwarded-Proto"
                factory.addEngineValves(valve)
            }
        }
}
