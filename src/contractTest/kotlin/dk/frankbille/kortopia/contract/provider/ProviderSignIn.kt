package dk.frankbille.kortopia.contract.provider

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import java.security.MessageDigest
import java.util.Base64

/**
 * The steps of signing in to the app with the [PretendProvider]: the app's window goes to the server, to the provider, back to the server and
 * then to the app. Each step can be done by itself, also by another version of the server than the one before.
 */
class ProviderSignIn(
    private val provider: PretendProvider,
    private val person: PretendPerson,
) {

    private var cookie = ""
    private var wayToProvider = ""

    /** What the app asks for, and keeps the [VERIFIER] of. */
    val startPath = "/auth/oidc/main/start?challenge=${checksum(VERIFIER)}&state=$STATE"

    /** The app opens its sign-in window. */
    fun start(client: Client): Answer {
        val answer = client.get(startPath).expect(302)
        cookie = answer.header("Set-Cookie")!!.substringBefore(';')
        wayToProvider = answer.header("Location")!!
        return answer
    }

    /** The person says yes at the provider, and the browser goes back to the server. */
    fun comeBack(client: Client): Answer =
        client.getAt(provider.approve(wayToProvider, person), "Cookie" to cookie)

    /** The code that the window ends with. */
    fun code(comingBack: Answer): String {
        val address = comingBack.expect(302).header("Location")!!
        check(address.startsWith("dk.frankbille.kortopia:/signed-in?")) { "The window ended at $address" }
        val answer = PretendProvider.query(address.substringAfter('?'))
        check(answer["state"] == STATE) { "The app got $answer" }
        return answer["code"] ?: error("The app got $answer")
    }

    /** The app swaps the code for a session. */
    fun finish(
        client: Client,
        code: String,
        device: String = "${person.name}'s phone",
    ): Answer =
        client.post("/auth/oidc/finish", mapOf("code" to code, "verifier" to VERIFIER, "device" to device))

    /** All of it up to the code, for what comes after. */
    fun codeFor(client: Client): String {
        start(client)
        return code(comeBack(client))
    }

    /** All of it. */
    fun signIn(client: Client): Client {
        val session = finish(client, codeFor(client)).expect(200)
        return client.withKey(session.text("key"))
    }

    companion object {

        const val VERIFIER = "a-verifier-that-is-the-same-each-time-in-the-tests"
        const val STATE = "a-state-of-the-app-in-the-tests"

        /** SHA-256 as base64url, as the app makes its challenge. */
        fun checksum(text: String): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))
    }
}
