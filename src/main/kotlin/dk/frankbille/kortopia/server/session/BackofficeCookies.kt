package dk.frankbille.kortopia.server.session

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import org.springframework.stereotype.Component

/**
 * The backoffice's two cookies: one for the browser that began a sign-in, and one for the session.
 *
 * Scripts can't read them. "Lax" keeps other sites from sending them along with a form or a picture, but not a site on
 * the same domain, such as another program of the owner's. So what changes something also needs a token from the page,
 * see `SecurityConfiguration`. `__Host-` makes the browser refuse a cookie with that name that was set by another
 * program on the same domain, or without https.
 */
@Component
class BackofficeCookies(
    properties: KortopiaProperties,
) {

    val signIn = BackofficeCookie("kortopia-backoffice-sign-in", properties.isHttps)
    val session = BackofficeCookie("kortopia-backoffice", properties.isHttps)
}
