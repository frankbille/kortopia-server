package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.backoffice.Browser
import dk.frankbille.kortopia.server.fixture.MOSSKIT
import dk.frankbille.kortopia.server.fixture.PEBBLIT
import dk.frankbille.kortopia.server.fixture.asked
import dk.frankbille.kortopia.server.fixture.considered
import dk.frankbille.kortopia.server.fixture.deliverScannedCards
import dk.frankbille.kortopia.server.fixture.gaveUp
import dk.frankbille.kortopia.server.fixture.scanRows
import dk.frankbille.kortopia.server.fixture.sentReplay
import dk.frankbille.kortopia.server.fixture.sentScan
import dk.frankbille.kortopia.server.provider.FakeProvider
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers

private val PAGES = listOf("", "/mixed-up", "/limits", "/versions").map { "/backoffice/scans$it" }

/** What holds for all the pages about scans. */
class ScanPagesTest {

    private val server get() = Backoffice.server

    @BeforeEach
    fun reset() {
        Backoffice.reset()
        server.deliverScannedCards()
    }

    @Test
    fun `nobody gets them without signing in to the backoffice`() {
        val phone = server.collector()
        phone.send(confirmedScan(1, PEBBLIT))
        val keys = listOf(server.admin().key, phone.key, server.sync().key).map { it!! }
        val others =
            listOf(emptyArray<String>()) +
                keys.flatMap {
                    listOf(arrayOf("Authorization", "Bearer $it"), arrayOf("Cookie", "kortopia-backoffice=$it"))
                }

        for (address in PAGES + "/backoffice/scans?by=set") {
            for (headers in others) {
                val request = HttpRequest.newBuilder(URI("http://localhost:${server.port}$address"))
                if (headers.isNotEmpty()) request.header(headers[0], headers[1])
                val answer = Server.http.send(request.build(), BodyHandlers.ofString())
                assertThat(answer.statusCode()).describedAs(address).isEqualTo(303)
                assertThat(answer.headers().firstValue("Location").get()).startsWith("/backoffice/sign-in")
                assertThat(answer.body()).describedAs(address).isEmpty()
                assertThat(answer.headers().firstValue("Cache-Control").get()).isEqualTo("no-store")
            }
        }
    }

    @Test
    fun `no page says who sent the scans`() {
        val user = server.createUser("quillfeather", email = "quill@example.org")
        val phone = server.signedIn("quillfeather", "Quillphone")
        phone.send(
            confirmedScan(1, PEBBLIT, "rule" to "artwork", "considered" to considered(PEBBLIT to 0.8)),
            sentScan(2, "truth" to "corrected", "rightCard" to MOSSKIT, "app" to "1.5 (28)"),
            sentScan(3, *asked(PEBBLIT, MOSSKIT), "truth" to "confirmed", "rightCard" to PEBBLIT),
            sentScan(4, *gaveUp()),
        )
        phone.sendReplays(sentReplay(1), sentReplay(1, "app" to "2.1 (32)"))
        val browser = Backoffice.signedIn()

        // Every page, and every choice on it, and on the pages that those lead to.
        val seen = LinkedHashSet<String>()
        val left = ArrayDeque(PAGES)
        while (left.isNotEmpty()) {
            val address = left.removeFirst()
            if (!seen.add(address)) continue
            // Whether each of them works is for the other tests: what is said when it doesn't is checked too.
            val page = browser.get(address)
            if (address in PAGES) assertThat(page.status).describedAs(address).isEqualTo(200)
            assertThat(page.html.lowercase()).describedAs(address).doesNotContain("quill", user.id.lowercase())
            left += page.links.filter { it.startsWith("/backoffice/scans") }
        }
        assertThat(seen.joinToString())
            .contains("by=language", "by=set", "by=device", "pictures=same", "rule=it-asked", "measure=frames")
            .contains("newer=", "app=")
    }

    @Test
    fun `they can be shown with the least there can be`() {
        for (scan in listOf(sentScan(1, *gaveUp()), sentScan(1, *asked(PEBBLIT)))) {
            reset()
            server.collector().send(scan)
            assertThat(server.scanRows()).hasSize(1)
            val browser = Backoffice.signedIn()
            val choices =
                listOf("?by=language", "?by=set", "?by=device").map { PAGES[0] + it } +
                    listOf("?measure=ahead", "?measure=frames").map { "/backoffice/scans/limits$it" }

            for (address in PAGES + choices) {
                assertThat(browser.get(address).status).describedAs("${scan["answer"]} $address").isEqualTo(200)
            }
        }
    }

    @Test
    fun `when receiving is turned off, the page says so and still has what came before`() {
        server.collector().send(confirmedScan(1, PEBBLIT), sentScan(2, *gaveUp()))
        val provider = FakeProvider()
        provider.claims = mapOf("sub" to "person-1", "preferred_username" to "mira", "groups" to listOf("admins"))

        Server(
            "--kortopia.scan-results=false",
            "--kortopia.public-url=http://localhost:1",
            "--kortopia.oidc.home.issuer=${provider.issuer}",
            "--kortopia.oidc.home.client-id=${FakeProvider.CLIENT}",
            "--kortopia.oidc.home.name=Home",
            "--kortopia.oidc.home.users-group=users",
            "--kortopia.oidc.home.admins-group=admins",
        ).use { off ->
            // Nothing can be sent to it, so what was sent to the other server is put into its database.
            off.deliverScannedCards()
            val userId = off.createUser("quillfeather").getId()
            off.jdbcTemplate.update("INSERT INTO scan_collection (user_id, number) VALUES (?, 1)", userId)
            for (row in server.scanRows()) {
                val copy = row + ("user_id" to userId)
                off.jdbcTemplate.update(
                    "INSERT INTO scan (${copy.keys.joinToString()}) VALUES (${copy.keys.joinToString { "?" }})",
                    *copy.values.toTypedArray(),
                )
            }
            val browser = Browser(off)
            browser.signIn(provider)

            val page = browser.get(PAGES[0])

            assertThat(page.text).contains(
                "Receiving is turned off in the server's settings, and the app sends nothing.",
                "From 2 scans of 1 different card .",
                "Right 1 of 1 known answers",
                "Gave up 1 of 2 scans",
            )
            for (address in PAGES) assertThat(browser.get(address).status).describedAs(address).isEqualTo(200)
        }
    }
}
