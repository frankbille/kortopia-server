package dk.frankbille.kortopia.contract.provider

import dk.frankbille.kortopia.contract.http.Client

/** Signs somebody in to the backoffice with the [PretendProvider], in a browser. */
object BackofficeSignIn {

    /** The settings that give the server a backoffice, for those in the group `moss-keepers`. */
    val settings = mapOf(
        "KORTOPIA_OIDC_MAIN_ADMINSGROUP" to "moss-keepers",
    )

    /** The browser afterwards, with the cookie of the session. */
    fun signIn(
        browser: Client,
        provider: PretendProvider,
        person: PretendPerson,
    ): Client {
        val start = browser.getAt("/backoffice/sign-in/main").expect(303)
        val cookie = start.header("Set-Cookie")!!.substringBefore(';')
        val back = browser.getAt(provider.approve(start.header("Location")!!, person), "Cookie" to cookie).expect(302)
        check(back.header("Location") == "/backoffice") { "The browser ended at ${back.header("Location")}" }
        val session = back.headers.getValue("set-cookie")
            .map { it.substringBefore(';') }
            .single { it.startsWith("__Host-kortopia-backoffice=") }
        return browser.with("Cookie", session)
    }
}
