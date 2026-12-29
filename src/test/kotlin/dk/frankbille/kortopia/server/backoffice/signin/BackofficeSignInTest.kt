package dk.frankbille.kortopia.server.backoffice.signin

import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.backoffice.Browser
import dk.frankbille.kortopia.server.key.Keys
import dk.frankbille.kortopia.server.provider.FakeProvider
import dk.frankbille.kortopia.server.user.UserService
import dk.frankbille.kortopia.server.user.administration.ChangeUserInput
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.time.Duration
import java.time.Instant

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BackofficeSignInTest {
    private lateinit var provider: FakeProvider
    private lateinit var server: Server

    @BeforeAll
    fun start() {
        provider = FakeProvider()
        server =
            Server(
                "--kortopia.public-url=http://localhost:1",
                "--kortopia.oidc.home.issuer=${provider.issuer}",
                "--kortopia.oidc.home.client-id=${FakeProvider.CLIENT}",
                "--kortopia.oidc.home.name=Home",
                "--kortopia.oidc.home.users-group=users",
                "--kortopia.oidc.home.admins-group=admins",
            )
    }

    @AfterAll
    fun stop() {
        server.close()
        provider.close()
    }

    @BeforeEach
    fun reset() {
        server.reset()
        server.clock.now = Instant.now()
        provider.changed = {}
        provider.userInfo = null
        groups("admins")
    }

    private fun groups(vararg names: String) {
        provider.claims = mapOf("sub" to "person-1", "preferred_username" to "mira", "groups" to names.toList())
    }

    private fun signedIn() = Browser(server).also { assertThat(it.signIn(provider).location).isEqualTo("/backoffice") }

    private fun Browser.isIn() = get("/backoffice").status == 200

    @Nested
    inner class WhoGetsIn {

        @Test
        fun `an administrator signs in, sees who they are, and signs out`() {
            val browser = Browser(server)
            assertThat(browser.get("/backoffice").location).isEqualTo("/backoffice/sign-in")
            val page = browser.get("/backoffice/sign-in")
            assertThat(page.links).contains("/backoffice/sign-in/home")
            assertThat(page.text).contains("Sign in with Home")
            assertThat(browser.signIn(provider).location).isEqualTo("/backoffice")
            assertThat(browser.cookies.keys).containsExactly("kortopia-backoffice")
            val overview = browser.get("/backoffice")
            assertThat(overview.html).contains("mira")
            assertThat(browser.get("/backoffice/sign-in").location).isEqualTo("/backoffice")
            val key = browser.cookies.getValue("kortopia-backoffice")
            assertThat(browser.submit(overview, "/backoffice/sign-out").location).isEqualTo("/backoffice/sign-in")
            assertThat(browser.cookies).isEmpty()
            browser.cookies["kortopia-backoffice"] = key
            assertThat(browser.isIn()).describedAs("the key is over, not only the cookie").isFalse()
        }

        @Test
        fun `being an administrator doesn't make a user`() {
            signedIn()
            assertThat(server.bean<UserService>().findUsers().map { it.username }).containsExactly(Server.ADMIN)
        }

        @Test
        fun `nobody else gets in, and is told so`() {
            for (names in listOf(
                arrayOf("users"),
                arrayOf(),
                arrayOf("Admins", "admins ", "admins,users", "all admins"),
            )) {
                groups(*names)
                val browser = Browser(server)
                val back = browser.signIn(provider)
                assertThat(back.location)
                    .describedAs(names.joinToString())
                    .isEqualTo("/backoffice/sign-in?problem=not-administrator")
                assertThat(browser.cookies).isEmpty()
                assertThat(browser.get(back.location!!).text).contains("You don't have access to the backoffice")
            }
        }

        @Test
        fun `without a word about groups nobody gets in`() {
            for (claim in listOf(null, 7, mapOf("admins" to true))) {
                provider.claims = mapOf("sub" to "person-1", "groups" to claim)
                assertThat(Browser(server).signIn(provider).location)
                    .describedAs("$claim")
                    .isEqualTo("/backoffice/sign-in?problem=no-groups")
            }
        }

        @Test
        fun `without a group for administrators there is no backoffice`() {
            val plain = Server.shared.also { it.reset() }
            for (address in listOf(
                "/backoffice",
                "/backoffice/sign-in",
                "/backoffice/sign-in/home",
                "/backoffice/style.css",
            )) {
                val answer = Browser(plain).get(address, "Authorization" to "Bearer ${plain.admin().key}")
                assertThat(answer.status).describedAs(address).isEqualTo(403)
                assertThat(answer.html).contains("not_allowed")
                assertThat(Browser(plain).get(address).status).describedAs(address).isEqualTo(401)
            }
        }
    }

    @Nested
    inner class TheSession {

        @Test
        fun `the session ends after eight hours, however much it is used`() {
            val browser = signedIn()
            repeat(7) {
                server.clock.forward(Duration.ofHours(1))
                assertThat(browser.isIn()).isTrue()
            }
            server.clock.forward(Duration.ofHours(1))
            val ended = browser.get("/backoffice")
            assertThat(ended.location).isEqualTo("/backoffice/sign-in?problem=ended")
            assertThat(browser.cookies).isEmpty()
        }

        @Test
        fun `somebody who is no longer an administrator is out everywhere, as soon as the provider says so`() {
            val laptop = signedIn()
            val phone = signedIn()
            provider.claims = mapOf("sub" to "person-2", "groups" to listOf("admins"))
            val another = signedIn()
            groups("users")
            Browser(server).signIn(provider)
            assertThat(laptop.isIn()).isFalse()
            assertThat(phone.isIn()).isFalse()
            assertThat(another.isIn()).isTrue()
        }

        @Test
        fun `turning off the user somebody has here also keeps them out of the backoffice`() {
            val browser = signedIn()
            val users = server.bean<UserService>()
            val mira = server.createUser("mira")
            server.jdbcTemplate.update(
                "INSERT INTO identity (id, user_id, issuer, subject, provider, created_at) " +
                    "VALUES ('i', ?, ?, 'person-1', 'home', 0)",
                mira.id,
                provider.issuer,
            )
            assertThat(browser.isIn()).isTrue()
            server.changeUser(mira.id, ChangeUserInput(disabled = true))
            assertThat(browser.isIn()).isFalse()
        }

        @Test
        fun `keys are only stored as checksums`() {
            val key = signedIn().cookies.getValue("kortopia-backoffice")
            val stored =
                server.jdbcTemplate
                    .queryForList("SELECT * FROM backoffice_session")
                    .toString()
            assertThat(stored)
                .doesNotContain(key)
                .doesNotContain(key.removePrefix(Keys.BACKOFFICE_PREFIX))
                .contains(Keys.hash(key))
        }

        @Test
        fun `over https the cookies can't be set or read by another site on the domain`() {
            Server(
                "--kortopia.public-url=https://cards.example.org",
                "--kortopia.oidc.home.issuer=${provider.issuer}",
                "--kortopia.oidc.home.client-id=${FakeProvider.CLIENT}",
                "--kortopia.oidc.home.admins-group=admins",
            ).use { secure ->
                secure.clock.now = Instant.now()
                val browser = Browser(secure)
                val start = browser.get("/backoffice/sign-in/home")
                assertThat(start.headers.firstValue("Set-Cookie").get())
                    .startsWith("__Host-")
                    .contains("; Secure")
                    .contains("Path=/;")
                    .doesNotContain("Domain")
                val back = browser.back(provider.approve(start.location!!))
                assertThat(back.location).isEqualTo("/backoffice")
                assertThat(back.headers.allValues("Set-Cookie"))
                    .anyMatch {
                        it.startsWith("__Host-kortopia-backoffice=kpb_") &&
                            "; Secure" in it &&
                            "Domain" !in it
                    }
                assertThat(browser.get("/backoffice").status).isEqualTo(200)
            }
        }
    }

    @Nested
    inner class AtTheProvider {

        @Test
        fun `another site can't begin a sign-in`() {
            for (site in listOf("cross-site", "same-site")) {
                assertThat(Browser(server).get("/backoffice/sign-in/home", "Sec-Fetch-Site" to site).location)
                    .isEqualTo("/backoffice/sign-in")
            }
            assertThat(server.jdbcTemplate.queryForObject("SELECT COUNT(*) FROM oidc_attempt", Int::class.java))
                .isZero()
            // The app's own way in can be opened from everywhere, but it has a limit of its own.
            val appStart = "/auth/oidc/home/start?challenge=${Keys.hash("x")}&state=${"s".repeat(16)}"
            repeat(61) { server.anonymous().get(appStart) }
            assertThat(Browser(server).get("/backoffice/sign-in/home", "Sec-Fetch-Site" to "same-origin").location)
                .startsWith(provider.issuer)
        }

        @Test
        fun `an answer from the provider only counts in the browser that began, once, and in time`() {
            val browser = Browser(server)
            val answer = provider.approve(browser.get("/backoffice/sign-in/home").location!!)
            assertThat(Browser(server).back(answer).status).describedAs("another browser").isEqualTo(400)
            val another = Browser(server).also { it.get("/backoffice/sign-in/home") }
            assertThat(another.back(answer).location).isEqualTo("/backoffice/sign-in?problem=again")
            val cookies = browser.cookies.toMap()
            assertThat(browser.back(answer).location).isEqualTo("/backoffice")
            val again = Browser(server).also { it.cookies += cookies }
            assertThat(again.back(answer).location).isEqualTo("/backoffice/sign-in?problem=again")
            assertThat(again.isIn()).isFalse()
            val slow = Browser(server)
            val late = provider.approve(slow.get("/backoffice/sign-in/home").location!!)
            server.clock.forward(Duration.ofMinutes(11))
            assertThat(slow.back(late).location).isEqualTo("/backoffice/sign-in?problem=again")
        }

        @Test
        fun `what was begun for the app can't be finished as the backoffice, nor the other way`() {
            groups("users", "admins")
            // Begun for the app. The browser has cookies from both, and tries the app's as the backoffice's.
            val start =
                server.anonymous().get(
                    "/auth/oidc/home/start?challenge=${Keys.hash("v".repeat(43))}&state=${"s".repeat(16)}",
                )
            val cookie =
                start.headers
                    .firstValue("Set-Cookie")
                    .get()
                    .substringBefore(';')
                    .substringAfter('=')
            val answer = provider.approve(start.headers.firstValue("Location").get())
            val swapped = Browser(server).also { it.cookies["kortopia-backoffice-sign-in"] = cookie }
            assertThat(swapped.back(answer).location).isEqualTo("/backoffice/sign-in?problem=again")
            val right =
                Browser(server).also {
                    it.cookies["kortopia-sign-in"] = cookie
                    it.cookies["kortopia-backoffice-sign-in"] = cookie
                }
            assertThat(right.back(answer).location).startsWith("dk.frankbille.kortopia:/signed-in?code=")
            assertThat(right.cookies).doesNotContainKey("kortopia-backoffice")

            // Begun for the backoffice.
            val browser = Browser(server)
            val forBackoffice = provider.approve(browser.get("/backoffice/sign-in/home").location!!)
            val asApp =
                Browser(server).also {
                    it.cookies["kortopia-sign-in"] = browser.cookies.getValue("kortopia-backoffice-sign-in")
                }
            assertThat(asApp.back(forBackoffice).status).isEqualTo(400)
            val state = forBackoffice.getValue("state")
            for (code in listOf(
                state,
                FakeProvider.CODE,
                "",
            )) {
                assertThat(finish(code, "v".repeat(43)).status).isEqualTo(400)
            }
            assertThat(browser.back(forBackoffice).location).isEqualTo("/backoffice")
        }

        private fun finish(
            code: String,
            verifier: String,
        ): Answer =
            server.anonymous().post(
                "/auth/oidc/finish",
                mapOf("code" to code, "verifier" to verifier, "device" to "iPhone"),
            )

        @Test
        fun `the way on is never chosen by the address`() {
            val evil = "https://evil.example.org"
            val browser = Browser(server)
            val start = browser.get("/backoffice/sign-in/home?next=$evil&redirect_uri=$evil&return=$evil")
            assertThat(FakeProvider.parse(start.location!!.substringAfter('?'))["redirect_uri"])
                .isEqualTo("http://localhost:1/api/v1/auth/oidc/home/callback")
            val wayOn =
                browser.back(provider.approve(start.location!!) + mapOf("next" to evil, "redirect" to evil)).location
            assertThat(wayOn).isEqualTo("/backoffice")
            val page = Browser(server).get("/backoffice/sign-in?problem=%3Cb%3E$evil&next=$evil")
            assertThat(page.html).doesNotContain("evil").doesNotContain("<b>")
        }

        @Test
        fun `a name from the provider is only text`() {
            provider.claims =
                mapOf("sub" to "person-1", "groups" to listOf("admins"), "preferred_username" to "<b>\${7*7}</b>")
            assertThat(signedIn().get("/backoffice").html).contains("&lt;b&gt;\${7*7}&lt;/b&gt;")
        }

        @Test
        fun `cancelling and mistakes lead back to the sign-in page`() {
            val browser = Browser(server)
            val state = provider.approve(browser.get("/backoffice/sign-in/home").location!!).getValue("state")
            assertThat(browser.back(mapOf("state" to state, "error" to "access_denied")).location)
                .isEqualTo("/backoffice/sign-in?problem=cancelled")
            provider.changed = { it.audience("another-app") }
            assertThat(Browser(server).signIn(provider).location).isEqualTo("/backoffice/sign-in?problem=failed")
            provider.changed = {}
            val other = Browser(server)
            val answer = provider.approve(other.get("/backoffice/sign-in/home").location!!)
            assertThat(other.back(answer + ("iss" to "https://evil.example.org")).location)
                .isEqualTo("/backoffice/sign-in?problem=failed")
        }
    }

    @Nested
    inner class WhatElseIsTried {

        @Test
        fun `the app's key doesn't open the backoffice, and the backoffice's key is no use for the API`() {
            val backoffice = signedIn().cookies.getValue("kortopia-backoffice")
            for (key in listOf(
                server.admin().key!!,
                server.sync().key!!,
                Keys.create(Keys.BACKOFFICE_PREFIX),
                "",
                "x".repeat(5000),
            )) {
                val browser = Browser(server)
                assertThat(browser.get("/backoffice", "Authorization" to "Bearer $key").status).isEqualTo(303)
                browser.cookies["kortopia-backoffice"] = key
                assertThat(browser.get("/backoffice").status).isEqualTo(303)
            }
            assertThat(Browser(server).get("/backoffice", "Authorization" to "Bearer $backoffice").status)
                .isEqualTo(303)
            for (path in listOf("/me", "/admin/users", "/sets", "/ingest/cards", "/changes/cards")) {
                assertThat(Client(server, backoffice).get(path).status).describedAs(path).isEqualTo(401)
                assertThat(server.anonymous().get(path, "Cookie" to "kortopia-backoffice=$backoffice").status)
                    .describedAs(path)
                    .isEqualTo(401)
            }
        }

        @Test
        fun `another site can't change anything, even with the cookie`() {
            val browser = signedIn()
            val other = signedIn().let { it.get("/backoffice").form("/backoffice/sign-out") }
            for (fields in listOf(emptyMap(), mapOf("_csrf" to ""), mapOf("_csrf" to Keys.create()), other)) {
                val answer = browser.post("/backoffice/sign-out", fields)
                assertThat(answer.status).isEqualTo(403)
                assertThat(answer.text).contains("Nothing was changed")
            }
            assertThat(browser.isIn()).isTrue()
            assertThat(browser.get("/backoffice/sign-out").status).describedAs("a link can't sign out").isEqualTo(404)
            assertThat(browser.isIn()).isTrue()
        }

        @Test
        fun `there is nothing else, and what is missing is a page`() {
            assertThat(Browser(server).get("/backoffice/nothing").status).isEqualTo(303)
            val missing = signedIn().get("/backoffice/nothing")
            assertThat(missing.status).isEqualTo(404)
            assertThat(missing.text).contains("There is no such page")
            assertThat(Browser(server).get("/backoffice/sign-in/other").status).isEqualTo(404)
            assertThat(Browser(server).get("/backofficeX").status).isEqualTo(401)
        }
    }
}
