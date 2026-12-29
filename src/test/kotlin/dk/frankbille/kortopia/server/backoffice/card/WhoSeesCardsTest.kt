package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.backoffice.Browser
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.images
import dk.frankbille.kortopia.server.fixture.picture
import dk.frankbille.kortopia.server.fixture.removed
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpResponse.BodyHandlers
import java.time.Duration

/** The cards and their pictures belong to others, so nobody gets them without being let in. */
class WhoSeesCardsTest {

    private val server get() = Backoffice.server
    private val sync by lazy { server.sync() }
    private val large = picture(300, 420)

    private val pictures = listOf("large", "small").map { "/backoffice/cards/en/card/moss1-001/$it" }
    private val pages =
        listOf(
            "/backoffice/cards",
            "/backoffice/cards?q=pebblit",
            "/backoffice/cards/en",
            "/backoffice/cards/en/set/moss1",
            "/backoffice/cards/en/card/moss1-001",
            "/backoffice/missing",
        ) +
            listOf("pictures", "prices", "sets", "removed").flatMap {
                listOf("/backoffice/missing/$it", "/backoffice/missing/$it/csv")
            }

    @BeforeEach
    fun reset() {
        Backoffice.reset()
        fill(server)
    }

    private fun fill(server: Server) {
        val sync = server.sync()
        sync.sets(set("en/moss1"))
        sync.cards(card("en/moss1-001"), card("en/moss1-002"))
        sync.images("large:en/moss1-001" to large)
    }

    private fun get(
        address: String,
        vararg headers: Pair<String, String>,
        server: Server = this.server,
    ): HttpResponse<ByteArray> {
        val request = HttpRequest.newBuilder(URI("http://localhost:${server.port}$address"))
        headers.forEach { (name, value) -> request.header(name, value) }
        return Server.http.send(request.build(), BodyHandlers.ofByteArray())
    }

    private fun cookies(browser: Browser) =
        "Cookie" to browser.cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }

    @Nested
    inner class WithoutBeingLetIn {

        /** Sent to sign in, with nothing of what was asked for. */
        private fun assertRefused(
            address: String,
            vararg headers: Pair<String, String>,
        ) {
            val answer = get(address, *headers)
            assertThat(answer.statusCode()).describedAs(address).isEqualTo(303)
            assertThat(answer.headers().firstValue("Location").get()).startsWith("/backoffice/sign-in")
            assertThat(answer.body()).describedAs(address).isEmpty()
            assertThat(answer.headers().firstValue("Cache-Control").get()).isEqualTo("no-store")
            assertThat(answer.headers().firstValue("ETag")).isEmpty()
        }

        @Test
        fun `nobody gets a page, a file or a picture without signing in to the backoffice`() {
            val version =
                Backoffice
                    .signedIn()
                    .get(
                        "/backoffice/cards/en/card/moss1-001",
                    ).html
                    .substringAfter("/large?v=")
                    .substringBefore('"')
            val browser = Backoffice.signedIn()
            val expired = cookies(browser)
            assertThat(get(pictures.first(), expired).statusCode()).isEqualTo(200)
            browser.submit(browser.get("/backoffice"), "/backoffice/sign-out")

            // Whoever uses the app, even as its administrator, has another key. It does nothing here, wherever
            // it is put.
            val keys = listOf(server.admin().key, server.signedIn("mira").key, sync.key).map { it!! }
            val others =
                listOf(emptyArray(), arrayOf(expired), arrayOf("Cookie" to "kortopia-backoffice=kpb_guessed")) +
                    keys.flatMap {
                        listOf(
                            arrayOf("Authorization" to "Bearer $it"),
                            arrayOf("Cookie" to "kortopia-backoffice=$it"),
                        )
                    }
            for (address in pages + pictures + "${pictures.first()}?v=$version") {
                for (headers in others) {
                    assertRefused(
                        address,
                        *headers,
                    )
                }
            }
        }

        @Test
        fun `a session that has run out no longer gets pictures`() {
            val cookie = cookies(Backoffice.signedIn())
            server.clock.forward(Duration.ofHours(8))
            for (address in pages + pictures) assertRefused(address, cookie)
        }

        @Test
        fun `other ways to write the address don't get around it`() {
            for (address in listOf(
                "/backoffice//cards/en/card/moss1-001/large",
                "//backoffice/cards/en/card/moss1-001/large",
                "/backoffice/cards/en/card/moss1-001/large;x=1",
                "/backoffice;x/cards/en/card/moss1-001/large",
                "/Backoffice/cards/en/card/moss1-001/large",
                "/%62ackoffice/cards/en/card/moss1-001/large",
                "/backoffice/sign-in/../cards/en/card/moss1-001/large",
                "/backoffice/sign-in/%2e%2e/cards/en/card/moss1-001/large",
                "/backoffice/style.css/../cards",
                "/backoffice/cards/en/card/moss1-001/large/",
                "/x/../backoffice/cards",
            )) {
                val answer = get(address)
                assertThat(answer.statusCode()).describedAs(address).isIn(303, 400, 401, 404)
                assertThat(answer.body()).describedAs(address).isNotEqualTo(large)
                assertThat(String(answer.body())).describedAs(address).doesNotContain("Pebblit")
            }
        }
    }

    @Nested
    inner class WhoGetsWhat {

        @Test
        fun `an administrator gets the picture, which only their own browser may keep`() {
            val browser = Backoffice.signedIn()
            val address =
                Regex(
                    "src=\"([^\"]*)\"",
                ).find(browser.get("/backoffice/cards/en/card/moss1-001").html)!!.groupValues[1]
            val answer = get(address, cookies(browser))
            assertThat(answer.statusCode()).isEqualTo(200)
            assertThat(answer.body()).isEqualTo(large)

            fun header(name: String) = answer.headers().firstValue(name).orElse("")
            assertThat(header("Content-Type")).isEqualTo("image/png")
            assertThat(header("X-Content-Type-Options")).isEqualTo("nosniff")
            assertThat(header("Cache-Control")).isEqualTo("private, max-age=31536000, immutable")
            assertThat(get(address, cookies(browser), "If-None-Match" to header("ETag")).statusCode()).isEqualTo(304)
            assertThat(
                get(address.substringBefore('?'), cookies(browser)).headers().firstValue("Cache-Control").get(),
            ).isEqualTo("private, no-cache")
        }

        @Test
        fun `the cookie of the backoffice opens nothing in the API, and a removed card's picture is only here`() {
            val cookie = cookies(Backoffice.signedIn())
            for (address in listOf(
                "/api/v1/images/en/moss1-001/large",
                "/api/v1/cards/en/moss1-001",
                "/api/v1/sets",
                "/api/v1/ingest/cards",
            )) {
                assertThat(get(address, cookie).statusCode()).describedAs(address).isEqualTo(401)
            }
            sync.cards(removed("en/moss1-001"))
            assertThat(server.signedIn("mira").get("/images/en/moss1-001/large").status).isEqualTo(404)
            assertThat(get(pictures.first(), cookie).body()).isEqualTo(large)
        }

        @Test
        fun `it is the same where the app needs no signing in, and without a backoffice there is nothing`() {
            val provider =
                arrayOf(
                    "--kortopia.public-catalog=true",
                    "--kortopia.public-url=http://localhost:1",
                    "--kortopia.oidc.home.issuer=http://localhost:1",
                    "--kortopia.oidc.home.client-id=x",
                )
            for ((settings, status) in listOf(
                provider + "--kortopia.oidc.home.admins-group=admins" to 303,
                provider to 401,
            )) {
                Server(*settings).use { server ->
                    fill(server)
                    assertThat(get("/api/v1/images/en/moss1-001/large", server = server).statusCode()).isEqualTo(200)
                    for (address in pages + pictures) {
                        assertThat(
                            get(address, server = server).statusCode(),
                        ).describedAs(address).isEqualTo(status)
                    }
                }
            }
        }
    }
}
