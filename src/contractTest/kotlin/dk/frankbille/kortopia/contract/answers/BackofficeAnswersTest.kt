package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptFile
import dk.frankbille.kortopia.contract.provider.BackofficeSignIn
import dk.frankbille.kortopia.contract.provider.PretendPerson
import dk.frankbille.kortopia.contract.provider.PretendProvider
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.Drawings
import dk.frankbille.kortopia.contract.world.MossHollow
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

/** Which addresses the backoffice has, and who gets what there. How the pages look isn't held still. */
class BackofficeAnswersTest {

    private val provider = PretendProvider()
    private val server = TestServer(settings = provider.settings() + BackofficeSignIn.settings)

    /** An address as it is written in the kept file, and as it is asked for: ids are random. */
    private val addresses = mutableListOf<Pair<String, String>>()

    @BeforeAll
    fun fill() {
        val deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        MossHollow.deliverPrices(deliverer)
        deliverer.deliverPictures(listOf("large:en/moss1-001" to Drawings.png(120))).expect(200)
        server.newUser("theo")
        server.newUser("mira")
        server.waitUntilWorkedOut()
    }

    @AfterAll
    fun stop() {
        server.close()
        provider.close()
    }

    @Test
    fun `each address answers nobody, an administrator and an app administrator's key`() {
        listAddresses()
        val administrator = BackofficeSignIn.signIn(
            server.anonymous(),
            provider,
            PretendPerson("keeper-of-the-pages", "ida", "ida@example.org", groups = listOf("moss-keepers")),
        )
        val visitors = listOf(
            "nobody" to server.anonymous(),
            "a signed-in administrator" to administrator,
            "an app administrator's key" to server.administrator(),
        )

        val table = buildString {
            for ((shown, address) in addresses) {
                appendLine("GET $shown")
                for ((visitor, client) in visitors) {
                    appendLine("    $visitor: ${summary(client, address)}")
                }
            }
        }

        KeptFile("backoffice-addresses").compare(table)
    }

    private fun summary(
        client: Client,
        address: String,
    ): String {
        val answer: Answer = client.getAt(address)
        // What the browser is given to take to the provider is random, and is kept by another test.
        val location = answer.header("Location")
            ?.replace(provider.issuer, "<the provider>")
            ?.let { if (it.startsWith("<the provider>")) it.substringBefore('?') + "?..." else it }
        return listOfNotNull(
            answer.status.toString(),
            answer.header("Content-Type"),
            location?.let { "-> $it" },
        ).joinToString(" ")
    }

    private fun listAddresses() {
        listOf(
            "/backoffice/sign-in",
            "/backoffice/sign-in/main",
            "/backoffice/sign-in/nobody",
            "/backoffice/style.css",
            "/backoffice",
            "/backoffice/",
            "/backoffice/cards",
            "/backoffice/cards?q=pebb",
            "/backoffice/cards/en",
            "/backoffice/cards/xx",
            "/backoffice/cards/en/set/moss1",
            "/backoffice/cards/en/set/nothing",
            "/backoffice/cards/en/card/moss1-001",
            "/backoffice/cards/en/card/moss1-999",
            "/backoffice/cards/en/card/moss1-001/small",
            "/backoffice/cards/en/card/moss1-001/large",
            "/backoffice/cards/en/card/moss1-002/small",
            "/backoffice/corrections",
            "/backoffice/missing",
            "/backoffice/missing/pictures",
            "/backoffice/missing/pictures/csv",
            "/backoffice/missing/prices",
            "/backoffice/missing/prices/csv",
            "/backoffice/missing/sets",
            "/backoffice/missing/sets/csv",
            "/backoffice/missing/removed",
            "/backoffice/missing/removed/csv",
            "/backoffice/missing/graded",
            "/backoffice/missing/graded/csv",
            "/backoffice/missing/nothing",
            "/backoffice/prices",
            "/backoffice/prices/days",
            "/backoffice/prices/changes",
            "/backoffice/prices/faults",
            "/backoffice/scans",
            "/backoffice/scans?by=nothing&app=nothing",
            "/backoffice/scans/mixed-up",
            "/backoffice/scans/limits",
            "/backoffice/scans/versions",
            "/backoffice/users",
            "/backoffice/deliveries",
            "/backoffice/keys",
            "/backoffice/maintenance",
            "/backoffice/maintenance/fetch-again",
            "/backoffice/nothing-here",
        ).forEach { addresses += it to it }
        val user = id("SELECT id FROM app_user WHERE username = 'theo'")
        val delivery = id("SELECT id FROM delivery WHERE kind = 'cards'")
        val key = id("SELECT id FROM sync_key")
        addresses += "/backoffice/users/<theo>" to "/backoffice/users/$user"
        addresses += "/backoffice/users/<theo>/delete" to "/backoffice/users/$user/delete"
        val receiver = id("SELECT id FROM app_user WHERE username = 'mira'")
        addresses += "/backoffice/users/<theo>/move" to "/backoffice/users/$user/move"
        addresses += "/backoffice/users/<theo>/move?to=<mira>" to "/backoffice/users/$user/move?to=$receiver"
        addresses += "/backoffice/users/nobody" to "/backoffice/users/nobody"
        addresses += "/backoffice/deliveries/<the delivery of cards>" to "/backoffice/deliveries/$delivery"
        addresses += "/backoffice/deliveries/nothing" to "/backoffice/deliveries/nothing"
        addresses += "/backoffice/keys/<the key>/withdraw" to "/backoffice/keys/$key/withdraw"
        addresses += "/backoffice/keys/nothing/withdraw" to "/backoffice/keys/nothing/withdraw"
    }

    private fun id(sql: String): String =
        server.database.value(sql) as String
}
