package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.provider.BackofficeSignIn
import dk.frankbille.kortopia.contract.provider.Friends
import dk.frankbille.kortopia.contract.provider.PretendPerson
import dk.frankbille.kortopia.contract.provider.PretendProvider
import dk.frankbille.kortopia.contract.server.TestServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestMethodOrder

/** What ends a session in the backoffice before its 8 hours are over. Those in it also use the app. */
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class BackofficeSessionEndsTest {

    private val provider = PretendProvider(givesRefreshTokens = true)
    private val server = TestServer(
        settings = provider.settings() +
            BackofficeSignIn.settings +
            ("KORTOPIA_OIDC_MAIN_USERSGROUP" to "moss-friends"),
    )
    private val friends = Friends(server, provider)

    @AfterAll
    fun stop() {
        server.close()
        provider.close()
    }

    @Test
    fun `their user in the app is turned off`() {
        val person = keeper("arne")
        val id = friends.signIn(person).get("/me").text("id")
        val browser = signedIn(person)

        server.administrator().patch("/admin/users/$id", mapOf("disabled" to true)).expect(200)

        browser.getAt("/backoffice").expect(303)
    }

    @Test
    fun `the provider says that they aren't in the group any more, when it is asked about their phone`() {
        val person = keeper("birte")
        val phone = friends.signIn(person)
        val browser = signedIn(person)

        provider.change(person.copy(groups = listOf("moss-friends")))
        friends.askAndWaitForNewToken(phone)

        server.waitUntil("the session has ended") { browser.getAt("/backoffice").status == 303 }
        // They may still use the app.
        phone.get("/me").expect(200)
    }

    @Test
    fun `they sign in to the app after being taken out of the group`() {
        val person = keeper("carlo")
        val browser = signedIn(person)

        friends.signIn(person.copy(groups = listOf("moss-friends")))

        browser.getAt("/backoffice").expect(303)
    }

    @Test
    @Order(Integer.MAX_VALUE)
    fun `another group is the one for administrators`() {
        val browser = signedIn(keeper("dorit"))

        server.startAgain()
        browser.getAt("/backoffice").expect(200)
        server.startAgain(changed = mapOf("KORTOPIA_OIDC_MAIN_ADMINSGROUP" to "moss-elders"))

        browser.getAt("/backoffice").expect(303)
    }

    private fun keeper(name: String): PretendPerson =
        friends.friend(name).copy(groups = listOf("moss-friends", "moss-keepers"))

    private fun signedIn(person: PretendPerson): Client {
        val browser = BackofficeSignIn.signIn(server.anonymous(), provider, person)
        browser.getAt("/backoffice").expect(200)
        return browser
    }
}
