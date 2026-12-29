package dk.frankbille.kortopia.server.security

import org.springframework.security.core.Authentication
import org.springframework.security.core.authority.AuthorityUtils
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken

/** @param who what a controller gets with `@AuthenticationPrincipal` */
internal fun createAuthentication(
    who: Any,
    vararg authorities: String,
): Authentication = PreAuthenticatedAuthenticationToken(who, null, AuthorityUtils.createAuthorityList(*authorities))

/** Spring Security's own filter forgets it afterwards. */
internal fun useForThisRequest(authentication: Authentication) {
    val context = SecurityContextHolder.createEmptyContext()
    context.authentication = authentication
    SecurityContextHolder.setContext(context)
}
