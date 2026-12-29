package dk.frankbille.kortopia.server.provider

import com.nimbusds.jose.jwk.gen.RSAKeyGenerator
import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.backoffice.Browser
import dk.frankbille.kortopia.server.key.Keys
import dk.frankbille.kortopia.server.key.SealedTokens
import dk.frankbille.kortopia.server.portfolio.Phone
import dk.frankbille.kortopia.server.portfolio.add
import dk.frankbille.kortopia.server.user.UserService
import dk.frankbille.kortopia.server.user.administration.ChangeUserInput
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import java.sql.Connection
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.sql.DataSource

/** While the app is in use, the provider is asked whether the person may go on. */
@ExtendWith(OutputCaptureExtension::class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MembershipCheckTest {

    private lateinit var provider: FakeProvider

    private lateinit var server: Server

    private val verifier = "v".repeat(43)

    private val password = "seven green teapots"

    private val hour = Duration.ofMinutes(61)

    @BeforeAll
    fun start() {
        provider = FakeProvider(refreshes = true)
        server = startServer("--kortopia.oidc.home.users-group=users", "--kortopia.oidc.home.admins-group=admins")
    }

    private fun startServer(vararg more: String) =
        Server(
            "--kortopia.public-url=http://localhost:1",
            "--kortopia.oidc.home.issuer=${provider.issuer}",
            "--kortopia.oidc.home.client-id=${FakeProvider.CLIENT}",
            *more,
        )

    @AfterAll
    fun stop() {
        server.close()
        provider.close()
    }

    @BeforeEach
    fun reset() {
        waitUntilSettled()
        server.reset()
        server.clock.now = Instant.now()
        server.bean<MembershipCheckService>().pauses = listOf(Duration.ZERO, Duration.ZERO)
        provider.apply {
            says = null
            grace = false
            beforeLooking = {}
            beforeAnswering = { true }
            signer = { sign(it, key) }
            changed = {}
            userInfo = null
            listOf(again, revoked, twice).forEach { it.clear() }
        }
    }

    private fun describePerson(
        name: String,
        vararg groups: String,
        more: Map<String, Any> = emptyMap(),
    ) {
        provider.claims = mapOf(
            "sub" to "id-of-$name",
            "preferred_username" to name,
            "email" to "$name@example.org",
            "email_verified" to true,
            "groups" to groups.toList(),
        ) + more
    }

    /** @param change what the person's own browser does with the address it is sent to */
    private fun fetchCode(
        at: Server = server,
        id: String = "home",
        by: FakeProvider = provider,
        change: (String) -> String = { it },
    ): Map<String, String> {
        val start = at.anonymous().get("/auth/oidc/$id/start?challenge=${Keys.hash(verifier)}&state=${"s".repeat(16)}")
        val cookie =
            start.headers
                .firstValue("Set-Cookie")
                .get()
                .substringBefore(';')
        val back = by.approve(change(start.headers.firstValue("Location").get()))
        val app =
            at.anonymous().get(
                "/auth/oidc/$id/callback?state=${back["state"]}&code=${back["code"]}",
                "Cookie" to cookie,
            )
        val answer =
            FakeProvider.parse(
                app.headers
                    .firstValue("Location")
                    .get()
                    .substringAfter('?'),
            )
        return mapOf("code" to (answer["code"] ?: answer.getValue("error")), "verifier" to verifier)
    }

    private fun signIn(at: Server = server): Answer =
        at.anonymous().post(
            "/auth/oidc/finish",
            fetchCode(at) + ("device" to "iPhone"),
        )

    private fun Answer.toClient(at: Server = server) = Client(at, get("key").asString())

    private fun Client.isIn() = get("/me").status == 200

    private fun signInWithPassword(login: String): Answer =
        server.anonymous().post(
            "/auth/sign-in",
            mapOf(
                "login" to login,
                "password" to password,
                "device" to "iPad",
            ),
        )

    /** Until the server has asked what it had to. */
    private fun waitUntilSettled(at: Server = server) = waitUntil { !at.bean<MembershipCheckService>().isBusy }

    private fun waitUntil(there: () -> Boolean) {
        val end = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        while (!there()) {
            check(System.nanoTime() < end) { "It didn't happen within 10 seconds" }
            Thread.sleep(5)
        }
    }

    /** Uses the app, and waits until the provider has been asked. True if that request was answered. */
    private fun Client.useTheApp(at: Server = server): Boolean = isIn().also { waitUntilSettled(at) }

    @Test
    fun `out of the group is out everywhere, also with a password and in the backoffice, and the portfolio stays`() {
        describePerson("mira", "users", "admins")
        val phone = signIn().toClient()
        val tablet = signIn().toClient()

        assertThat(Phone(phone).sync(add())).isEmpty()

        val browser = Browser(server).also { it.signIn(provider) }
        assertThat(browser.get("/backoffice").status).isEqualTo(200)

        describePerson("bo", "users")
        val bo = signIn().toClient()

        describePerson("mira", "chess")
        server.clock.forward(hour)

        assertThat(phone.useTheApp()).describedAs("this one is still answered").isTrue()

        for (client in listOf(phone, tablet)) assertThat(client.isIn()).isFalse()
        assertThat(browser.get("/backoffice").status).isNotEqualTo(200)
        assertThat(bo.useTheApp()).isTrue()
        assertThat(signIn()["code"].asString()).isEqualTo("not_in_group")

        describePerson("mira", "users")
        val back = Phone(signIn().toClient())
        back.sync()

        assertThat(back.copies).hasSize(1)
        assertThat(phone.isIn()).isFalse()
    }

    @Test
    fun `an answer that isn't signed, or isn't about them or for us, is no answer, but the next token in it is kept`() {
        describePerson("mira", "users")
        val phone = signIn().toClient()
        val other = RSAKeyGenerator(2048).keyID("one").generate()
        val wrong =
            listOf<() -> Unit>(
                { provider.signer = { provider.sign(it, other) } },
                { provider.signer = provider::unsigned },
                {
                    provider.signer =
                        provider::signedWithSecret
                },
                { provider.changed = { it.subject("id-of-bo") } },
                { provider.changed = { it.audience("another") } },
                {
                    provider.changed =
                        { it.issuer("http://localhost:2") }
                },
                { provider.changed = { it.expirationTime(java.util.Date(0)) } },
                {
                    provider.changed =
                        { it.claim("groups", null) }
                },
            )
        val readExpiry = {
            phone
                .get("/me/sessions")["sessions"]
                .single()
                .get("expiresAt")
                .asLong()
        }
        val before = readExpiry()
        for ((number, make) in wrong.withIndex()) {
            provider.signer = { provider.sign(it, provider.key) }
            provider.changed = {}
            make()
            server.clock.forward(hour)
            assertThat(phone.useTheApp()).isTrue()
            assertThat(phone.isIn()).describedAs("$number").isTrue()
            assertThat(readExpiry())
                .describedAs("$number doesn't count as a yes")
                .isEqualTo(before)
        }
        provider.signer = { provider.sign(it, provider.key) }
        provider.changed = {}
        server.clock.forward(hour)
        phone.useTheApp()

        assertThat(readExpiry()).isGreaterThan(before)
        assertThat(provider.twice).isEmpty()
    }

    @Nested
    inner class StayingSignedIn {

        @Test
        fun `whoever uses the app stays signed in, and whoever doesn't for a month signs in again`() {
            describePerson("mira", "users")
            val signedIn = signIn()
            var phone = signedIn.toClient()

            assertThat(provider.scopes).contains("offline_access")

            repeat(10) {
                server.clock.forward(Duration.ofDays(20))
                assertThat(phone.useTheApp())
                    .describedAs("after ${20 * it + 20} days")
                    .isTrue()
                phone = phone.post("/auth/renew").toClient()
            }
            assertThat(provider.again).hasSize(10).doesNotHaveDuplicates()
            assertThat(
                phone
                    .get("/me/sessions")["sessions"]
                    .single()
                    .get("expiresAt")
                    .asLong(),
            ).isEqualTo(server.clock.millis() + Duration.ofDays(30).toMillis())

            server.clock.forward(Duration.ofDays(31))
            assertThat(phone.isIn()).isFalse()
            assertThat(signIn()["user"].get("id")).isEqualTo(signedIn["user"].get("id"))
        }

        @Test
        fun `the provider is asked once an hour, however much the app is used`() {
            describePerson("mira", "users")
            val phone = signIn().toClient()
            repeat(5) { phone.useTheApp() }

            assertThat(provider.again).describedAs("it has just said so").isEmpty()

            server.clock.forward(hour)
            (1..20).map { CompletableFuture.supplyAsync { phone.isIn() } }.forEach { assertThat(it.get()).isTrue() }
            waitUntilSettled()
            repeat(3) { phone.useTheApp() }

            assertThat(provider.again).hasSize(1)

            server.clock.forward(hour)
            phone.useTheApp()

            assertThat(provider.again).hasSize(2)
            assertThat(provider.twice).isEmpty()
        }

        @Test
        fun `a slow provider holds nothing up`() {
            describePerson("mira", "users")
            val phone = signIn().toClient()
            val wait = CountDownLatch(1)
            provider.beforeAnswering = { wait.await(4, TimeUnit.SECONDS) }
            server.clock.forward(hour)
            val began = System.nanoTime()
            repeat(20) { assertThat(phone.isIn()).isTrue() }
            waitUntil { provider.again.size == 1 }

            assertThat(Duration.ofNanos(System.nanoTime() - began)).isLessThan(Duration.ofSeconds(3))
            assertThat(server.bean<MembershipCheckService>().isBusy).isTrue()

            wait.countDown()
            waitUntilSettled()

            assertThat(phone.isIn()).isTrue()
        }
    }

    @Nested
    inner class BeingPutOut {

        @Test
        fun `a provider that says no ends it, whether it is about the person or the token`() {
            describePerson("mira", "users")
            for (no in listOf("disabled", "denied")) {
                describePerson("mira", "users")
                val phone = signIn().toClient()
                val tablet = signIn().toClient()
                describePerson("mira", "users", more = mapOf(no to true))
                server.clock.forward(hour)
                phone.useTheApp()
                assertThat(phone.isIn()).describedAs(no).isFalse()
                tablet.useTheApp()
                assertThat(tablet.isIn()).describedAs("$no, the other one").isFalse()
            }
        }

        @Test
        fun `when one device is out, the others are asked about the next time, and stay if they may`() {
            describePerson("mira", "users")
            val tablet = signIn().toClient()
            for (turnedOff in listOf(false, true)) {
                val before = provider.tokens.keys.toSet()
                val phone = signIn().toClient()
                val token = (provider.tokens.keys - before).single()
                server.clock.forward(hour)
                tablet.useTheApp()
                // The phone's token is over, as when it wasn't used for longer than that lives.
                if (turnedOff) {
                    describePerson(
                        "mira",
                        "users",
                        more = mapOf("disabled" to true),
                    )
                } else {
                    provider.tokens.remove(token)
                }
                val asked = provider.again.size
                phone.useTheApp()
                assertThat(phone.isIn()).isFalse()
                assertThat(tablet.useTheApp()).isTrue()
                assertThat(provider.again)
                    .describedAs("not after an hour, but now")
                    .hasSize(asked + 2)
                assertThat(tablet.isIn()).isEqualTo(!turnedOff)
            }
        }

        @Test
        fun `trouble at the provider ends nothing, until the days are over`() {
            describePerson("mira", "users")
            val phone = signIn().toClient()
            val troubles =
                listOf(
                    500 to mapOf("error" to "invalid_grant"),
                    503 to emptyMap<String, String>(),
                    400 to mapOf("error" to "invalid_request"),
                    401 to mapOf("error" to "invalid_client"),
                    429 to emptyMap<String, String>(),
                    200 to "what?",
                    200 to emptyMap<String, String>(),
                    200 to mapOf("access_token" to "at", "id_token" to "a.b.c"),
                    302 to emptyMap<String, String>(),
                    400 to listOf("invalid_grant"),
                )
            for (trouble in troubles) {
                provider.says = trouble
                server.clock.forward(hour)
                assertThat(phone.useTheApp()).isTrue()
                assertThat(phone.isIn()).describedAs("$trouble").isTrue()
            }
            provider.says = null
            server.clock.forward(hour)
            phone.useTheApp()
            server.clock.forward(Duration.ofDays(29))
            provider.says = 500 to emptyMap<String, String>()

            assertThat(phone.useTheApp())
                .describedAs("the days began again with the last good answer")
                .isTrue()

            server.clock.forward(Duration.ofDays(1))
            assertThat(phone.isIn()).isFalse()
        }

        @Test
        fun `when the answer is lost it asks once more, with the same token`() {
            describePerson("mira", "users")
            val phone = signIn().toClient()
            server.clock.forward(hour)
            var lost = 0
            provider.beforeAnswering = { lost++ > 0 }
            provider.grace = true
            phone.useTheApp()

            assertThat(provider.again.toSet()).hasSize(1)
            assertThat(provider.again.size).isGreaterThan(1)

            provider.grace = false
            server.clock.forward(hour)
            phone.useTheApp()

            assertThat(phone.isIn()).isTrue()
            assertThat(provider.again.toSet())
                .describedAs("the token that came with the second answer")
                .hasSize(2)
        }

        @Test
        fun `trouble with the database isn't told as being signed out`() {
            describePerson("mira", "users")
            val phone = signIn().toClient()
            val taken = ArrayList<Connection>()
            val answer =
                try {
                    val source = server.bean<DataSource>()
                    repeat(10) { taken += source.connection }
                    phone.get("/me")
                } finally {
                    taken.forEach(Connection::close)
                }

            assertThat(answer.status).isEqualTo(503)
            assertThat(answer["code"].asString()).isEqualTo("unavailable")
            assertThat(phone.isIn()).isTrue()
        }
    }

    @Nested
    inner class RenewingTheKey {

        @Test
        fun `the key can be renewed while the old one still works, and either can ask`() {
            describePerson("mira", "users")
            val first = signIn().toClient()
            // The answer with the new key is lost, and the old key asks.
            first.post("/auth/renew")
            server.clock.forward(hour)

            assertThat(first.useTheApp()).isTrue()
            assertThat(provider.again).hasSize(1)

            val second = first.post("/auth/renew").toClient()
            server.clock.forward(hour)

            assertThat(first.useTheApp()).isTrue()

            server.clock.forward(hour)
            assertThat(second.useTheApp()).isTrue()
            assertThat(provider.again).hasSize(3)
            assertThat(first.isIn()).isFalse()

            val third = second.post("/auth/renew").toClient()
            server.clock.forward(hour)

            assertThat(third.useTheApp()).isTrue()
            assertThat(provider.again).hasSize(4)
            assertThat(provider.twice).isEmpty()

            describePerson("mira", "chess")
            server.clock.forward(hour)
            third.useTheApp()

            assertThat(third.isIn()).isFalse()
        }

        @Test
        fun `renewing while the provider is asked loses nothing`() {
            describePerson("mira", "users")
            var phone = signIn().toClient()
            repeat(15) {
                server.clock.forward(hour)
                val using = (1..4).map { CompletableFuture.supplyAsync { phone.isIn() } }
                val renewed = phone.post("/auth/renew")
                using.forEach { assertThat(it.get()).isTrue() }
                phone = renewed.toClient()
                assertThat(phone.isIn()).isTrue()
                waitUntilSettled()
            }

            assertThat(provider.again).hasSize(15)
            assertThat(provider.twice).isEmpty()
        }

        @Test
        fun `a request made while the server stops keeps the next token`() {
            val own = startServer("--kortopia.oidc.home.users-group=users")
            own.clock.now = Instant.now()
            describePerson("mira", "users")
            val phone = signIn(own).toClient(own)
            provider.beforeAnswering = {
                Thread.sleep(300)
                true
            }
            own.clock.forward(hour)
            phone.isIn()
            waitUntil { provider.again.size == 1 }
            val jdbc = own.jdbcTemplate
            val before =
                jdbc.queryForObject(
                    "SELECT refresh_token FROM session WHERE device = 'iPhone'",
                    String::class.java,
                )
            own.bean<MembershipCheckService>().stop()

            assertThat(
                jdbc.queryForObject("SELECT refresh_token FROM session WHERE device = 'iPhone'", String::class.java),
            ).isNotEqualTo(before)

            own.close()
        }

        @Test
        fun `everything at the same time uses no token twice, and all are out together`() {
            describePerson("mira", "users")
            val keys = (1..4).map { signIn().toClient() }.toMutableList()
            repeat(10) { round ->
                server.clock.forward(hour)
                provider.beforeAnswering = {
                    Thread.sleep(round % 5 * 3L)
                    true
                }
                val renewed =
                    keys
                        .map { old ->
                            val renewing = CompletableFuture.supplyAsync { old.post("/auth/renew") }
                            val using = (1..2).map { CompletableFuture.supplyAsync { old.isIn() } }
                            renewing to using
                        }.map { (renewing, using) ->
                            using.forEach { it.get() }
                            renewing.get().toClient()
                        }
                waitUntilSettled()
                keys.clear()
                keys += renewed
                keys.forEach { assertThat(it.isIn()).describedAs("round $round").isTrue() }
                waitUntilSettled()
            }

            assertThat(provider.twice).isEmpty()
            assertThat(provider.again.size).isGreaterThanOrEqualTo(40)

            describePerson("mira", "chess")
            server.clock.forward(hour)
            keys.first().useTheApp()
            keys.forEach { assertThat(it.isIn()).isFalse() }
        }
    }

    @Nested
    inner class TheToken {

        @Test
        fun `the token is nowhere to be read, and not in the log`(output: CapturedOutput) {
            describePerson("mira", "users")
            val code = fetchCode()
            val inAttempt =
                server.jdbcTemplate
                    .queryForList(
                        "SELECT refresh_token FROM oidc_attempt",
                        String::class.java,
                    ).single()!!
            val state = server.jdbcTemplate.queryForObject("SELECT state_hash FROM oidc_attempt", String::class.java)!!
            val token = String(SealedTokens.open(inAttempt, SealedTokens.deriveKey(code.getValue("code")), state)!!)

            assertThat(provider.tokens).containsKey(token)

            val phone = server.anonymous().post("/auth/oidc/finish", code + ("device" to "iPhone"))
            assertThat(phone.text).doesNotContain("refresh")

            val client = phone.toClient()
            server.clock.forward(hour)
            client.useTheApp()
            provider.says = 400 to mapOf("error" to "invalid_request", "error_description" to token)
            server.clock.forward(hour)
            client.useTheApp()
            val row =
                server.jdbcTemplate
                    .queryForMap("SELECT * FROM session WHERE device = 'iPhone'")
                    .toString() + inAttempt
            for (secret in provider.used + provider.tokens.keys + client.key!!) {
                assertThat(row).doesNotContain(secret)
                assertThat(output.all).doesNotContain(secret)
            }
            // Neither the checksum in the database nor another session's key opens it.
            val session =
                server.jdbcTemplate.queryForMap(
                    "SELECT id, key_hash, token_key FROM session WHERE device = 'iPhone'",
                )
            val (id, hash, sealed) = listOf("id", "key_hash", "token_key").map { session[it] as String }

            assertThat(SealedTokens.open(sealed, SealedTokens.deriveKey(hash), id)).isNull()
            assertThat(SealedTokens.open(sealed, SealedTokens.deriveKey(client.key), "another")).isNull()
            assertThat(SealedTokens.open(sealed, SealedTokens.deriveKey(client.key), id)).hasSize(32)
        }

        @Test
        fun `signing out gives the token back, and so does ending one's own session or user`() {
            describePerson("mira", "users")
            for (leave in listOf<(Client) -> Answer>(
                { it.post("/auth/sign-out") },
                {
                    it.delete(
                        "/me/sessions/" +
                            it
                                .get("/me/sessions")["sessions"]
                                .first { session ->
                                    session.get("current").asBoolean()
                                }.get("id")
                                .asString(),
                    )
                },
                { it.post("/me/delete", emptyMap<String, String>()) },
            )) {
                val before = provider.tokens.keys.toSet()
                val phone = signIn().toClient()
                val token = (provider.tokens.keys - before).single()
                assertThat(leave(phone).status).isEqualTo(204)
                waitUntil { token in provider.revoked }
                assertThat(phone.isIn()).isFalse()
            }
        }

        @Test
        fun `signing out while the provider is asked gives the next token back`() {
            describePerson("mira", "users")
            val phone = signIn().toClient()
            val wait = CountDownLatch(1)
            provider.beforeAnswering = { wait.await(4, TimeUnit.SECONDS) }
            server.clock.forward(hour)
            phone.isIn()
            waitUntil { provider.again.isNotEmpty() }

            assertThat(phone.post("/auth/sign-out").status).isEqualTo(204)

            wait.countDown()
            waitUntilSettled()
            waitUntil { (provider.revoked - provider.again.toSet()).size == 1 }

            assertThat(phone.isIn()).isFalse()
        }

        @Test
        fun `ending a session from elsewhere, or turning the user off, removes the token`() {
            describePerson("mira", "users")
            val countTokens = {
                server.jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM session WHERE refresh_token IS NOT NULL",
                    Long::class.java,
                )
            }
            val first = signIn()
            signIn()

            assertThat(countTokens()).isEqualTo(2)
            assertThat(first.toClient().delete("/me/sessions").status).isEqualTo(204)
            assertThat(countTokens()).isEqualTo(1)

            server.changeUser(first["user"].get("id").asString(), ChangeUserInput(disabled = true))
            assertThat(countTokens()).isEqualTo(0)
        }

        @Test
        fun `whatever an administrator does in the backoffice to end a session, removes the token`() {
            val countTokens = {
                server.jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM session WHERE refresh_token IS NOT NULL",
                    Long::class.java,
                )
            }
            describePerson("nora", "users", "admins")
            val browser = Browser(server).also { it.signIn(provider) }
            describePerson("mira", "users")

            fun act(
                id: String,
                action: String,
                vararg fields: Pair<String, String>,
            ) {
                assertThat(countTokens()).isNotZero()
                val page = "/backoffice/users/$id"
                assertThat(
                    browser
                        .submit(
                            browser.get(
                                if (action ==
                                    "delete"
                                ) {
                                    "$page/delete"
                                } else {
                                    page
                                },
                            ),
                            "$page/$action",
                            *fields,
                        ).status,
                ).isEqualTo(303)
                assertThat(countTokens()).describedAs(action).isZero()
            }
            val id = signIn()["user"].get("id").asString()
            act(
                id,
                "sign-out-device",
                "session" to server.jdbcTemplate.queryForObject("SELECT id FROM session", String::class.java)!!,
            )
            repeat(2) { signIn() }
            act(id, "sign-out")
            val phone = signIn().toClient()
            act(id, "turn-off")
            server.clock.forward(hour)

            assertThat(phone.useTheApp()).isFalse()
            assertThat(provider.again)
                .describedAs("nobody asks about somebody who is out")
                .isEmpty()

            browser.get("/backoffice/users/$id").let { browser.submit(it, "/backoffice/users/$id/turn-on") }
            signIn()
            act(id, "delete", "name" to "mira")
        }

        @Test
        fun `somebody who isn't let in has no token kept`() {
            describePerson("mira", "chess")
            val code = fetchCode()

            assertThat(provider.revoked).hasSize(1)
            assertThat(
                server.anonymous().post("/auth/oidc/finish", code + ("device" to "x"))["code"].asString(),
            ).isEqualTo("not_in_group")

            server.createUser("bo", email = "bo@example.org", password = password)
            describePerson("bo", "users")

            assertThat(signIn()["code"].asString()).isEqualTo("no_user")

            waitUntil { provider.revoked.size == 2 }
        }

        @Test
        fun `without a group for the app no token is asked for or kept`() {
            startServer("--kortopia.oidc.home.admins-group=admins").use { half ->
                half.clock.now = Instant.now()
                half.createUser("mira", email = "mira@example.org", password = password, isEmailTrusted = true)
                describePerson("mira", "admins")
                val phone = signIn(half).toClient(half)
                assertThat(provider.scopes).doesNotContain("offline_access")
                half.clock.forward(Duration.ofDays(100))
                assertThat(phone.useTheApp(half)).isTrue()
                assertThat(provider.again).isEmpty()
                assertThat(
                    half.jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM session WHERE refresh_token IS NOT NULL",
                        Long::class.java,
                    ),
                ).isZero()
            }
            Browser(server).signIn(provider)

            assertThat(provider.scopes)
                .describedAs("the backoffice never asks for it")
                .doesNotContain("offline_access")
        }

        @Test
        fun `taking the scope out of the address in one's own browser doesn't get around being asked`() {
            val without: (String) -> String = { it.replace("+offline_access", "").replace("%20offline_access", "") }
            describePerson("bo", "users")
            signIn()
            describePerson("mira", "users")

            assertThat(fetchCode(change = without)["code"]).isEqualTo("failed")
            assertThat(provider.scopes).doesNotContain("offline_access")
            assertThat(signIn().status).isEqualTo(200)
        }
    }

    @Nested
    inner class OtherWaysIn {

        @Test
        fun `a password makes no session that nobody asks about`() {
            describePerson("mira", "users")
            val phone = signIn().toClient()

            assertThat(phone.put("/me/password", mapOf("new" to password)).status).isEqualTo(204)
            assertThat(signInWithPassword("mira")["code"].asString()).isEqualTo("use_provider")
            assertThat(phone.post("/auth/sign-out").status).isEqualTo(204)
            assertThat(
                signInWithPassword("mira")["code"].asString(),
            ).describedAs("also when no session is left").isEqualTo("use_provider")
        }

        @Test
        fun `adding the provider to a user makes the session one that is asked about`() {
            val users = server.bean<UserService>()
            server.createUser("mira", password = password)
            val tablet = signInWithPassword("mira").toClient()
            val phone = signInWithPassword("mira").toClient()
            val unused = phone.post("/auth/renew").toClient()
            describePerson("mira", "users")

            assertThat(phone.post("/me/identities", fetchCode() + ("password" to password)).status).isEqualTo(200)
            assertThat(unused.isIn()).describedAs("it couldn't open the token").isFalse()

            repeat(3) {
                server.clock.forward(Duration.ofDays(20))
                assertThat(phone.useTheApp()).isTrue()
            }
            assertThat(tablet.isIn())
                .describedAs("nobody can ask about it, so its days are over")
                .isFalse()
            // A second time there is a token already.
            assertThat(phone.post("/me/identities", fetchCode() + ("password" to password)).status).isEqualTo(200)

            waitUntil { provider.revoked.size == 1 }
            describePerson("mira", "users", more = mapOf("disabled" to true))
            server.clock.forward(hour)
            phone.useTheApp()

            assertThat(phone.isIn()).isFalse()
        }

        @Test
        fun `a session without a token ends when the provider says no about one that has`() {
            val users = server.bean<UserService>()
            server.createUser("mira", password = password)
            val tablet = signInWithPassword("mira").toClient()
            val phone = signInWithPassword("mira").toClient()
            describePerson("mira", "users")
            phone.post("/me/identities", fetchCode() + ("password" to password))

            assertThat(tablet.isIn()).isTrue()

            describePerson("mira", "users", more = mapOf("disabled" to true))
            server.clock.forward(hour)
            phone.useTheApp()

            assertThat(tablet.isIn()).isFalse()
        }

        @Test
        fun `an administrator with a password isn't thrown out by the provider`() {
            val users = server.bean<UserService>()
            server.createUser("boss", password = password, isAdministrator = true)
            val boss = signInWithPassword("boss").toClient()
            describePerson("boss", "users")
            boss.post("/me/identities", fetchCode() + ("password" to password))
            for (no in listOf("denied", "disabled")) {
                val phone = signIn().toClient()
                describePerson("boss", "users", more = mapOf(no to true))
                server.clock.forward(hour)
                phone.useTheApp()
                boss.useTheApp()
                assertThat(phone.isIn()).describedAs(no).isTrue()
                assertThat(boss.isIn()).isTrue()
                describePerson("boss", "users")
            }

            assertThat(signInWithPassword("boss").status).isEqualTo(200)
        }

        @Test
        fun `a provider without a group is no way around the one that decides`() {
            FakeProvider().use { other ->
                startServer(
                    "--kortopia.oidc.home.users-group=users",
                    "--kortopia.oidc.other.issuer=${other.issuer}",
                    "--kortopia.oidc.other.client-id=${FakeProvider.CLIENT}",
                ).use { both ->
                    both.clock.now = Instant.now()
                    describePerson("mira", "users")
                    val phone = signIn(both).toClient(both)
                    other.claims = mapOf("sub" to "mira-elsewhere")
                    assertThat(phone.post("/me/identities", fetchCode(both, "other", other)).status).isEqualTo(200)
                    val elsewhere =
                        both.anonymous().post(
                            "/auth/oidc/finish",
                            fetchCode(both, "other", other) + ("device" to "iPad"),
                        )
                    assertThat(elsewhere["code"].asString()).isEqualTo("use_provider")
                    assertThat(signIn(both).status).isEqualTo(200)
                }
            }
        }

        @Test
        fun `signing out on the phone while it is asked about doesn't throw the tablet out`() {
            server.createUser("mira", password = password)
            val tablet = signInWithPassword("mira").toClient()
            val phone = signInWithPassword("mira").toClient()
            describePerson("mira", "users")

            assertThat(phone.post("/me/identities", fetchCode() + ("password" to password)).status).isEqualTo(200)

            server.clock.forward(hour)
            // The provider hears of the signing out first, and so it says no to the question.
            provider.beforeLooking = { waitUntil { provider.revoked.isNotEmpty() } }

            assertThat(phone.post("/auth/sign-out").status).isEqualTo(204)

            waitUntilSettled()
            assertThat(phone.isIn()).isFalse()
            assertThat(tablet.isIn()).isTrue()
        }
    }
}
