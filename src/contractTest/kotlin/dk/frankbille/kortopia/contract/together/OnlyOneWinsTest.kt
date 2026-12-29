package dk.frankbille.kortopia.contract.together

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.provider.PretendPerson
import dk.frankbille.kortopia.contract.provider.PretendProvider
import dk.frankbille.kortopia.contract.provider.ProviderSignIn
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import dk.frankbille.kortopia.contract.world.PretendPortfolio
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/**
 * The same thing asked for by several at the same moment, where only one may get it or where it may only count once.
 */
class OnlyOneWinsTest {

    private val provider = PretendProvider(givesRefreshTokens = true)
    private val server = TestServer(
        settings = provider.settings() + ("KORTOPIA_OIDC_MAIN_USERSGROUP" to "moss-friends"),
    )
    private val deliverer = server.newDeliverer()
    private val anna = server.newUser("anna")

    @BeforeAll
    fun fill() {
        MossHollow.deliverCards(deliverer)
    }

    @AfterAll
    fun stop() {
        server.close()
        provider.close()
    }

    @Test
    fun `a code from the provider is good for one session`() {
        val signIn = ProviderSignIn(provider, friend("mira"))
        val code = signIn.codeFor(server.anonymous())

        val answers = AtTheSameTime.times(5) { signIn.finish(server.anonymous(), code) }

        assertThat(statuses(answers)).containsExactly(200, 400, 400, 400, 400)
    }

    @Test
    fun `somebody new who signs in on three devices is one user`() {
        val signIns = List(3) { ProviderSignIn(provider, friend("nora")) }
        val codes = signIns.map { it.codeFor(server.anonymous()) }

        val answers = AtTheSameTime.times(3) { signIns[it].finish(server.anonymous(), codes[it]) }

        assertThat(statuses(answers)).containsExactly(200, 200, 200)
        assertThat(answers.map { it.json.get("user").get("id").asString() }.toSet()).hasSize(1)
    }

    /** Its refresh token is good for one use, so asking twice would sign the phone out. */
    @Test
    fun `the provider is asked once when a phone asks for many things`() {
        val phone = ProviderSignIn(provider, friend("olga")).signIn(server.anonymous())
        val id = phone.get("/me").text("id")
        val asked = provider.askedAgain.size
        server.database.update("UPDATE session SET ask_at = 1 WHERE user_id = ?", id)

        val answers = AtTheSameTime.times(6) { phone.get("/sets") }

        assertThat(statuses(answers).toSet()).containsExactly(200)
        server.waitUntil("the provider was asked") { provider.askedAgain.size > asked }
        server.waitUntil("the next time to ask is saved") {
            server.database.value("SELECT ask_at FROM session WHERE user_id = ?", id) != 1L
        }
        phone.get("/me").expect(200)
        assertThat(provider.askedAgain).hasSize(asked + 1)
        assertThat(provider.badRefreshTokens).isEmpty()
    }

    @Test
    fun `a key that is renewed by several requests at once still works, and so does the last new one`() {
        val phone = server.anonymous().signIn("anna", TestServer.PASSWORD, "a phone in a hurry")

        val answers = AtTheSameTime.times(5) { phone.post("/auth/renew") }
        assertThat(statuses(answers).toSet()).containsExactly(200)
        phone.get("/me").expect(200)

        val keys = answers.map { phone.withKey(it.text("key")) }
        assertThat(keys.count { it.get("/me").status == 200 }).isEqualTo(1)
        phone.get("/me").expect(401)
    }

    @Test
    fun `a username is given to one`() {
        val keeper = server.administrator()
        val request = mapOf("username" to "petra", "password" to TestServer.PASSWORD, "administrator" to false)

        val answers = AtTheSameTime.times(5) { keeper.post("/admin/users", request) }

        assertThat(statuses(answers)).containsExactly(201, 409, 409, 409, 409)
    }

    @Test
    fun `two administrators can't take it from each other`() {
        val keeper = server.administrator()
        val ida = server.newUser("ida", administrator = true)
        val ids = listOf(ida, keeper).map { it.get("/me").text("id") }

        val answers = AtTheSameTime.all(
            { keeper.patch("/admin/users/${ids[0]}", mapOf("administrator" to false)) },
            { ida.patch("/admin/users/${ids[1]}", mapOf("administrator" to false)) },
        )

        assertThat(answers.count { it.status == 200 }).isEqualTo(1)
        val left = "SELECT COUNT(*) FROM app_user WHERE administrator AND NOT disabled"
        assertThat(server.database.value(left)).isEqualTo(1L)
        server.database.update("UPDATE app_user SET administrator = TRUE WHERE username = ?", TestServer.ADMINISTRATOR)
    }

    @Test
    fun `the same changes to a portfolio are saved once`() {
        val berta = server.newUser("berta")
        val changes = mapOf("changes" to PretendPortfolio.everythingThatCanHappen)

        val answers = AtTheSameTime.times(5) { berta.post("/portfolio/sync", changes) }

        assertThat(statuses(answers).toSet()).containsExactly(200)
        assertThat(answers.map { it.json.get("refused").size() }.toSet()).containsExactly(0)
        assertThat(copies(berta)).isEqualTo(4)
        assertThat(answers.map { it.json.get("copies").toString() }.toSet()).hasSize(1)
    }

    @Test
    fun `the same old portfolio is imported once`() {
        val cleo = server.newUser("cleo")

        val answers = AtTheSameTime.times(5) { cleo.post("/portfolio/import", PretendPortfolio.import).expect(200) }

        assertThat(answers.sumOf { it.json.get("added").asInt() }).isEqualTo(3)
        assertThat(copies(cleo)).isEqualTo(3)
    }

    @Test
    fun `the same cards and prices are added once`() {
        val card = MossHollow.fernling + ("id" to "en/moss1-050")
        val price = MossHollow.price("en/moss1-001", market = 100)

        val cards = AtTheSameTime.times(4) { deliverer.deliver("/ingest/cards", listOf(card)).expect(200) }
        val prices = AtTheSameTime.times(4) {
            deliverer.deliver(MossHollow.pricesAddress(MossHollow.FIRST_DAY), listOf(price)).expect(200)
        }

        for (answers in listOf(cards, prices)) {
            assertThat(answers.sumOf { it.json.get("added").asInt() }).isEqualTo(1)
            assertThat(answers.sumOf { it.json.get("unchanged").asInt() }).isEqualTo(3)
        }
        assertThat(anna.get("/cards/en/moss1-001/prices").expect(200).json.get("prices")).hasSize(1)
    }

    private fun friend(name: String): PretendPerson =
        PretendPerson("person-$name", name, groups = listOf("moss-friends"))

    private fun copies(client: Client): Int =
        client.post("/portfolio/sync", mapOf("changes" to emptyList<Any>())).expect(200).json.get("copies").size()

    private fun statuses(answers: List<Answer>): List<Int> =
        answers.map { it.status }.sorted()
}
