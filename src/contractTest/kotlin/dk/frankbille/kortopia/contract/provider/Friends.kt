package dk.frankbille.kortopia.contract.provider

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.server.TestServer
import java.time.Duration

/**
 * Those who may use the [server] because they are in the group `moss-friends` at the [provider], and those who may not.
 */
class Friends(
    private val server: TestServer,
    private val provider: PretendProvider,
) {

    fun friend(name: String): PretendPerson =
        PretendPerson("group-$name", name, "$name@example.org", groups = listOf("moss-friends"))

    fun stranger(name: String): PretendPerson =
        PretendPerson("group-$name", name, "$name@example.org", groups = listOf("moss-others"))

    /** On another device each time. */
    fun signIn(person: PretendPerson): Client =
        ProviderSignIn(provider, person).signIn(server.anonymous())

    /** The answer when signing in, also when it is a no. */
    fun trySigningIn(person: PretendPerson): Answer {
        val signIn = ProviderSignIn(provider, person)
        return signIn.finish(server.anonymous(), signIn.codeFor(server.anonymous()))
    }

    /** The user, who has a password, adds the provider as a way in. */
    fun add(
        user: Client,
        person: PretendPerson,
    ): Answer {
        val code = ProviderSignIn(provider, person).codeFor(server.anonymous())
        return user.post(
            "/me/identities",
            mapOf("code" to code, "verifier" to ProviderSignIn.VERIFIER, "password" to TestServer.PASSWORD),
        )
    }

    /** The provider is asked the next time this session is used. */
    fun askAgainWith(phone: Client) {
        server.database.update("UPDATE session SET ask_at = 1 WHERE id = ?", session(phone))
    }

    fun askAndWaitForNewToken(phone: Client) {
        val before = saved(phone, "refresh_token")
        checkNotNull(before) { "There is nothing to ask the provider with" }
        askAgainWith(phone)
        server.waitUntil("a new token is saved") {
            phone.get("/me").expect(200)
            saved(phone, "refresh_token") != before
        }
    }

    /** So long ago the provider last said yes, for the session and for the person. It isn't asked now. */
    fun makeAnswerOld(
        phone: Client,
        age: Duration,
    ) {
        val now = System.currentTimeMillis()
        val session = session(phone)
        server.database.update(
            "UPDATE identity SET confirmed_at = ? WHERE user_id = (SELECT user_id FROM session WHERE id = ?)",
            now - age.toMillis(),
            session,
        )
        server.database.update(
            "UPDATE session SET confirmed_at = ?, ask_at = ? WHERE id = ? AND refresh_token IS NOT NULL",
            now - age.toMillis(),
            now + Duration.ofDays(1).toMillis(),
            session,
        )
    }

    /** What the database has in this [column] about the session. */
    fun saved(
        phone: Client,
        column: String,
    ): Any? =
        server.database.value("SELECT $column FROM session WHERE id = ?", session(phone))

    private fun session(phone: Client): String =
        phone.get("/me/sessions").expect(200).json.get("sessions").values()
            .single { it.get("current").asBoolean() }
            .get("id")
            .asString()
}
