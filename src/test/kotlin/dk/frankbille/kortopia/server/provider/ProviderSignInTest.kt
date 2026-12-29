package dk.frankbille.kortopia.server.provider

import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.key.Keys
import dk.frankbille.kortopia.server.user.administration.ChangeUserInput
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.net.URLEncoder
import java.time.Duration
import java.time.Instant
import java.util.Date

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProviderSignInTest {

    private lateinit var provider: FakeProvider

    private lateinit var server: Server

    private val verifier = "v".repeat(20) + Keys.create()

    private val state = "state-made-by-the-app"

    @BeforeAll
    fun start() {
        provider = FakeProvider()
        server =
            Server(
                "--kortopia.public-url=http://localhost:1",
                "--kortopia.oidc.home.issuer=${provider.issuer}",
                "--kortopia.oidc.home.client-id=${FakeProvider.CLIENT}",
                "--kortopia.oidc.home.client-secret=only a test",
                "--kortopia.oidc.home.name=Home",
                "--kortopia.oidc.other.issuer=",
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
        provider.claims =
            mapOf(
                "sub" to "person-1",
                "email" to "mira@example.org",
                "email_verified" to true,
                "preferred_username" to "mira",
            )
        provider.userInfo = null
        provider.signer = { provider.sign(it, provider.key) }
        provider.changed = {}
        server.clock.now = Instant.now() // the provider's tokens are checked against the real time
    }

    private fun begin(challenge: String = Keys.hash(verifier)): BegunSignIn {
        val answer = server.anonymous().get("/auth/oidc/home/start?challenge=$challenge&state=$state")
        assertThat(answer.status).isEqualTo(302)
        val cookie = answer.headers.firstValue("Set-Cookie").get()
        assertThat(cookie).contains("HttpOnly").contains("SameSite=Lax")
        return BegunSignIn(answer.headers.firstValue("Location").get(), cookie.substringBefore(';'))
    }

    private fun returnFromProvider(
        query: Map<String, String>,
        cookie: String?,
    ): Answer {
        val text = query.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, Charsets.UTF_8)}" }
        return server.anonymous().get(
            "/auth/oidc/home/callback?$text",
            *(
                if (cookie ==
                    null
                ) {
                    emptyArray()
                } else {
                    arrayOf("Cookie" to cookie)
                }
            ),
        )
    }

    /** What the app is opened with. */
    private fun readAppAnswer(answer: Answer): Map<String, String> {
        assertThat(answer.status).isEqualTo(302)
        val location = answer.headers.firstValue("Location").get()
        assertThat(location).startsWith("dk.frankbille.kortopia:/signed-in?")
        return FakeProvider.parse(location.substringAfter('?')).also { assertThat(it["state"]).isEqualTo(state) }
    }

    private fun fetchCode(): String {
        val begun = begin()
        return readAppAnswer(returnFromProvider(provider.approve(begun.authorize), begun.cookie))["code"]
            ?: error("no code")
    }

    private fun finishSignIn(
        code: String,
        verifier: String = this.verifier,
    ) = server.anonymous().post(
        "/auth/oidc/finish",
        mapOf("code" to code, "verifier" to verifier, "device" to "iPhone"),
    )

    private fun createUser(
        name: String,
        email: String?,
        trusted: Boolean,
        administrator: Boolean = false,
    ) = server.createUser(
        name,
        email = email,
        password = "seven green teapots",
        isAdministrator = administrator,
        isEmailTrusted = trusted,
    )

    @Test
    fun `signs in the user an administrator made with that email, and knows them by the provider's id from then on`() {
        val mira = createUser("mira", "Mira@example.org", trusted = true)
        val first = finishSignIn(fetchCode())

        assertThat(first.status).isEqualTo(200)
        assertThat(first["user"].get("id").asString()).isEqualTo(mira.id)
        assertThat(
            Client(server, first["key"].asString())
                .get("/me")["identities"]
                .single()
                .get("provider")
                .asString(),
        ).isEqualTo("home")
        assertThat(
            provider.received.last()["authorization"],
        ).describedAs("the server signs in at the provider with its secret").startsWith("Basic ")

        provider.claims = mapOf("sub" to "person-1", "email" to "moved@example.org", "email_verified" to true)
        assertThat(finishSignIn(fetchCode())["user"].get("id").asString()).isEqualTo(mira.id)

        provider.claims = mapOf("sub" to "person-2", "email" to "mira@example.org", "email_verified" to true)
        assertThat(finishSignIn(fetchCode()).status)
            .describedAs("somebody else has got the email since")
            .isEqualTo(403)
    }

    @Nested
    inner class SigningIn {

        @Test
        fun `is listed for the app`() {
            val providers = server.anonymous().get("/server")["providers"]
            assertThat(
                providers.toList().map {
                    it.get("id").asString() to it.get("name").asString()
                },
            ).containsExactly("home" to "Home")
            assertThat(
                server.anonymous().get("/auth/oidc/other/start?challenge=${Keys.hash("x")}&state=$state").status,
            ).isEqualTo(404)
        }

        @Test
        fun `an email alone is never enough`() {
            createUser("mira", "mira@example.org", trusted = true)
            for (verified in listOf(false, null, "true")) {
                provider.claims =
                    mapOf("sub" to "person-1", "email" to "mira@example.org", "email_verified" to verified)
                assertThat(
                    finishSignIn(fetchCode())["code"].asString(),
                ).describedAs("verified: $verified").isEqualTo("no_user")
            }
        }

        @Test
        fun `an email the user wrote themselves isn't believed, nor is one of an administrator`() {
            createUser("impostor", "mira@example.org", trusted = false)
            assertThat(finishSignIn(fetchCode()).status).isEqualTo(403)
            createUser("boss", "boss@example.org", trusted = true, administrator = true)
            provider.claims = mapOf("sub" to "person-9", "email" to "boss@example.org", "email_verified" to true)
            assertThat(finishSignIn(fetchCode()).status).isEqualTo(403)
        }

        @Test
        fun `a disabled user doesn't get in`() {
            val mira = createUser("mira", "mira@example.org", trusted = true)
            assertThat(finishSignIn(fetchCode()).status).isEqualTo(200)
            server.changeUser(mira.id, ChangeUserInput(disabled = true))
            assertThat(finishSignIn(fetchCode())["code"].asString()).isEqualTo("no_user")
        }

        @Test
        fun `where people may sign up, a new person gets a user of their own`() {
            Server(
                "--kortopia.sign-up=true",
                "--kortopia.public-url=http://localhost:1",
                "--kortopia.oidc.home.issuer=${provider.issuer}",
                "--kortopia.oidc.home.client-id=${FakeProvider.CLIENT}",
            ).use { open ->
                val before = server
                server = open
                try {
                    open.clock.now = Instant.now()
                    val taken =
                        open.anonymous().post(
                            "/auth/sign-up",
                            mapOf(
                                "username" to "mira",
                                "email" to "mira@example.org",
                                "password" to "seven green teapots",
                                "device" to "x",
                            ),
                        )
                    assertThat(taken.status).isEqualTo(200)
                    val new = finishSignIn(fetchCode())
                    assertThat(new.status).isEqualTo(200)
                    assertThat(new["user"].get("username").asString()).isEqualTo("mira2")
                    assertThat(new["user"].has("email")).isFalse()
                    assertThat(finishSignIn(fetchCode())["user"].get("id")).isEqualTo(new["user"].get("id"))
                    assertThat(provider.received.last()["authorization"])
                        .describedAs("no secret, only PKCE")
                        .isEmpty()
                    assertThat(
                        open
                            .anonymous()
                            .post(
                                "/auth/sign-up",
                                mapOf(
                                    "username" to "MIRA",
                                    "password" to "seven green teapots",
                                    "device" to "x",
                                ),
                            ).status,
                    ).isEqualTo(409)
                } finally {
                    server = before
                }
            }
        }
    }

    @Nested
    inner class ProvidersOfAUser {

        @Test
        fun `a user who is signed in can add a provider, and take it away again`() {
            createUser("mira", null, trusted = false)
            val mira = server.signedIn("mira")
            val added =
                mira.post(
                    "/me/identities",
                    mapOf(
                        "code" to fetchCode(),
                        "verifier" to verifier,
                        "password" to "seven green teapots",
                    ),
                )

            assertThat(added["identities"].size()).isEqualTo(1)
            assertThat(finishSignIn(fetchCode())["user"].get("username").asString()).isEqualTo("mira")

            val other = server.signedIn("other")
            assertThat(
                other
                    .post(
                        "/me/identities",
                        mapOf(
                            "code" to fetchCode(),
                            "verifier" to verifier,
                            "password" to "seven green teapots",
                        ),
                    ).status,
            ).isEqualTo(409)

            val identity = added["identities"].single().get("id").asString()
            assertThat(other.delete("/me/identities/$identity").status).isEqualTo(404)
            assertThat(mira.delete("/me/identities/$identity").status).isEqualTo(204)
            assertThat(finishSignIn(fetchCode()).status).isEqualTo(403)
        }

        @Test
        fun `somebody with only the key of a session can't add a way in of their own`() {
            createUser("mira", null, trusted = false)
            val mira = server.signedIn("mira")
            for (password in listOf(null, "a guess")) {
                val answer =
                    mira.post(
                        "/me/identities",
                        mapOf("code" to fetchCode(), "verifier" to verifier) +
                            (password?.let { mapOf("password" to it) } ?: emptyMap()),
                    )
                assertThat(answer.status).isEqualTo(403)
                assertThat(answer["code"].asString()).isEqualTo("wrong_password")
            }

            assertThat(mira.get("/me")["identities"].size()).isZero()
        }

        @Test
        fun `the last way to sign in can't be taken away`() {
            val only = server.signedIn("only")
            val identity =
                only
                    .post(
                        "/me/identities",
                        mapOf(
                            "code" to fetchCode(),
                            "verifier" to verifier,
                            "password" to "seven green teapots",
                        ),
                    )["identities"]
                    .single()
                    .get("id")
                    .asString()

            assertThat(only.delete("/me/identities/$identity")["code"].asString()).isEqualTo("last_way_in")
        }
    }

    @Nested
    inner class WhatIsNotBelieved {

        @Test
        fun `the code is good once, for two minutes, and only for the app that began`() {
            createUser("mira", "mira@example.org", trusted = true)
            val once = fetchCode()

            assertThat(finishSignIn(once).status).isEqualTo(200)
            assertThat(finishSignIn(once).status).isEqualTo(400)

            val stolen = fetchCode()
            assertThat(finishSignIn(stolen, "w".repeat(50)).status).isEqualTo(400)
            assertThat(finishSignIn(stolen).status)
                .describedAs("used up by the wrong try")
                .isEqualTo(400)

            val old = fetchCode()
            server.clock.forward(Duration.ofMinutes(3))

            assertThat(finishSignIn(old).status).isEqualTo(400)
        }

        @Test
        fun `an answer from the provider only counts in the browser that began, once, and in time`() {
            val begun = begin()
            val answer = provider.approve(begun.authorize)

            assertThat(returnFromProvider(answer, null).status).isEqualTo(400)
            assertThat(returnFromProvider(answer, "kortopia-sign-in=${Keys.create()}").status).isEqualTo(400)
            assertThat(returnFromProvider(answer - "state", begun.cookie).status).isEqualTo(400)
            assertThat(returnFromProvider(answer + ("state" to Keys.create()), begun.cookie).status).isEqualTo(400)
            assertThat(readAppAnswer(returnFromProvider(answer, begun.cookie))).containsKey("code")
            assertThat(returnFromProvider(answer, begun.cookie).status).isEqualTo(400)

            val slow = begin()
            val late = provider.approve(slow.authorize)
            server.clock.forward(Duration.ofMinutes(11))

            assertThat(returnFromProvider(late, slow.cookie).status).isEqualTo(400)
        }

        @Test
        fun `tells the app when the person changed their mind`() {
            val begun = begin()
            val state = provider.approve(begun.authorize)["state"]!!
            assertThat(
                readAppAnswer(returnFromProvider(mapOf("state" to state, "error" to "access_denied"), begun.cookie)),
            ).containsEntry("error", "cancelled").doesNotContainKey("code")
        }

        @Test
        fun `a token that isn't right gives no code`() {
            createUser("mira", "mira@example.org", trusted = true)
            val stranger = RSAKeyGenerator(2048).keyID("one").generate()
            val wrong: Map<String, () -> Unit> =
                mapOf(
                    "signed by another" to { provider.signer = { provider.sign(it, stranger) } },
                    "not signed" to { provider.signer = provider::unsigned },
                    "signed with a shared secret" to { provider.signer = provider::signedWithSecret },
                    "for another app" to { provider.changed = { it.audience("another-app") } },
                    "from another issuer" to { provider.changed = { it.issuer("https://evil.example.org") } },
                    "too old" to
                        { provider.changed = { it.expirationTime(Date(System.currentTimeMillis() - 600_000)) } },
                    "for another attempt" to { provider.changed = { it.claim("nonce", "another") } },
                    "without a nonce" to { provider.changed = { it.claim("nonce", null) } },
                )
            for ((what, make) in wrong) {
                provider.signer = { provider.sign(it, provider.key) }
                provider.changed = {}
                make()
                val begun = begin()
                assertThat(
                    readAppAnswer(returnFromProvider(provider.approve(begun.authorize), begun.cookie)),
                ).describedAs(what).containsEntry("error", "failed").doesNotContainKey("code")
            }
        }

        @Test
        fun `an email that is only in the user info counts when it is about the same person`() {
            createUser("mira", "mira@example.org", trusted = true)
            provider.claims = mapOf("sub" to "person-1")
            provider.userInfo = mapOf("sub" to "somebody-else", "email" to "mira@example.org", "email_verified" to true)
            assertThat(finishSignIn(fetchCode()).status).isEqualTo(403)
            provider.userInfo = mapOf("sub" to "person-1", "email" to "mira@example.org", "email_verified" to true)
            assertThat(finishSignIn(fetchCode()).status).isEqualTo(200)
        }

        @Test
        fun `the way back can't be chosen by the request`() {
            assertThat(
                server.anonymous().get("/auth/oidc/home/start?challenge=short&state=$state").status,
            ).isEqualTo(400)
            assertThat(
                server.anonymous().get("/auth/oidc/home/start?challenge=${Keys.hash("x")}&state=x").status,
            ).isEqualTo(400)

            val challenge = Keys.hash("x")
            val browser =
                server.anonymous().get(
                    "/auth/oidc/home/start?challenge=$challenge&state=$state&redirect_uri=https://evil.example.org",
                )
            assertThat(
                FakeProvider.parse(browser.headers.firstValue("Location").get())["redirect_uri"],
            ).isEqualTo("http://localhost:1/api/v1/auth/oidc/home/callback")
        }
    }
}
