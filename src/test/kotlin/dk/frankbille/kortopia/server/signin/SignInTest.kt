package dk.frankbille.kortopia.server.signin

import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.attemptlimit.AttemptLimitService
import dk.frankbille.kortopia.server.session.SessionService
import dk.frankbille.kortopia.server.user.UserService
import dk.frankbille.kortopia.server.user.administration.ChangeUserInput
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

class SignInTest {

    private val server = Server.shared

    private val password = "seven green teapots"

    @BeforeEach
    fun reset() = server.reset()

    private fun createUser(
        name: String = "mira",
        email: String? = "Mira@example.org",
    ) = server.createUser(name, email = email, password = password, isEmailTrusted = true)

    private fun signIn(
        login: String,
        password: String = this.password,
        vararg headers: Pair<String, String>,
    ): Answer =
        server.anonymous().send(
            "POST",
            "/auth/sign-in",
            Answer.mapper.writeValueAsBytes(
                mapOf(
                    "login" to login,
                    "password" to password,
                    "device" to "iPad",
                ),
            ),
            "application/json",
            *headers,
        )

    private fun Answer.toClient() = Client(server, get("key").asString())

    private fun postRaw(
        path: String,
        body: java.net.http.HttpRequest.BodyPublisher,
    ): Int =
        Server.http
            .send(
                java.net.http.HttpRequest
                    .newBuilder(
                        java.net.URI("http://localhost:${server.port}/api/v1$path"),
                    ).header("Content-Type", "application/json")
                    .POST(body)
                    .build(),
                java.net.http.HttpResponse.BodyHandlers
                    .ofString(),
            ).statusCode()

    @Nested
    inner class SigningIn {

        @Test
        fun `signs in with the username or the email, however they are written`() {
            createUser()
            for (login in listOf("mira", "MIRA", "mira@example.org", " Mira@Example.org ")) {
                val answer = signIn(login)
                assertThat(answer.status).isEqualTo(200)
                assertThat(answer.toClient().get("/me")["username"].asString()).isEqualTo("mira")
            }
        }

        @Test
        fun `gives the same answer whatever is wrong`() {
            createUser()
            val off = createUser("odd", null)
            server.changeUser(off.id, ChangeUserInput(disabled = true))
            server.createUser("nopassword")
            val answers =
                listOf(
                    signIn("mira", "not the password"),
                    signIn("nobody"),
                    signIn("odd"),
                    signIn("nopassword", ""),
                    signIn("x".repeat(255)),
                )

            assertThat(answers.map { it.status }).containsOnly(401)
            assertThat(answers.map { it.text }.toSet()).hasSize(1)
        }

        @Test
        fun `takes as long for a user that doesn't exist`() {
            createUser()

            fun measureSignIn(login: String) =
                (1..7)
                    .map {
                        server.bean<AttemptLimitService>().forgetAll()
                        val start = System.nanoTime()
                        signIn(login, "wrong password")
                        System.nanoTime() - start
                    }.sorted()[3] / 1e6
            measureSignIn("mira")
            val known = measureSignIn("mira")
            val unknown = measureSignIn("nobody")

            assertThat(unknown).isBetween(known * 0.5, known * 2.0)
        }

        @Test
        fun `nobody can make a user for themselves`() {
            val answer =
                server.anonymous().post(
                    "/auth/sign-up",
                    mapOf(
                        "username" to "newcomer",
                        "password" to password,
                        "device" to "iPhone",
                    ),
                )
            assertThat(answer.status).isEqualTo(403)
            assertThat(answer["code"].asString()).isEqualTo("sign_up_off")
            assertThat(server.bean<UserService>().findUserByLogin("newcomer")).isNull()
        }
    }

    @Nested
    inner class Guessing {

        @Test
        fun `stops guessing, and lets the right one in again later`() {
            createUser()
            repeat(10) { assertThat(signIn("mira", "guess number $it").status).isEqualTo(401) }
            val stopped = signIn("mira")

            assertThat(stopped.status).isEqualTo(429)
            assertThat(
                stopped.headers
                    .firstValue("Retry-After")
                    .get()
                    .toInt(),
            ).isBetween(1, 900)
            assertThat(
                signIn("mira@example.org").status,
            ).describedAs("the email is another name to guess with, from the same address").isEqualTo(200)

            server.clock.forward(Duration.ofMinutes(16))
            assertThat(signIn("mira").status).isEqualTo(200)
        }

        @Test
        fun `stops one address from trying many users, and doesn't believe who it says it is`() {
            val answers = (1..60).map { signIn("nobody$it", "guess", "X-Forwarded-For" to "10.1.2.$it") }
            assertThat(answers.take(50).map { it.status }).containsOnly(401)
            assertThat(answers.drop(50).map { it.status }).containsOnly(429)
        }

        @Test
        fun `many guesses at the same time don't slip through`() {
            createUser()
            val statuses =
                (1..40)
                    .map { number ->
                        java.util.concurrent.CompletableFuture
                            .supplyAsync { signIn("mira", "guess number $number").status }
                    }.map { it.get() }

            assertThat(statuses.count { it == 401 }).isEqualTo(10)
        }

        @Test
        fun `signing in correctly doesn't use up attempts`() {
            createUser()
            repeat(15) { assertThat(signIn("mira").status).isEqualTo(200) }
        }
    }

    @Nested
    inner class Sessions {

        @Test
        fun `a session doesn't begin when an administrator changed the user meanwhile`() {
            createUser()
            val users = server.bean<UserService>()
            val sessions = server.bean<SessionService>()
            val before = users.findUserByLogin("mira")!!
            server.changeUser(before.id, ChangeUserInput(password = "eight blue kettles"))

            assertThat(sessions.beginSession(before, "iPhone")).isNull()

            val after = users.findUserByLogin("mira")!!
            assertThat(sessions.beginSession(after, "iPhone")).isNotNull()

            server.changeUser(after.id, ChangeUserInput(disabled = true))
            assertThat(sessions.beginSession(after, "iPhone")).isNull()
        }

        @Test
        fun `a session is renewed without losing it when the answer is lost`() {
            createUser()
            val old = signIn("mira").toClient()
            val lost = old.post("/auth/renew") // never arrives

            assertThat(lost.status).isEqualTo(200)
            assertThat(old.get("/me").status).isEqualTo(200)

            val new = old.post("/auth/renew").toClient()
            assertThat(lost.toClient().get("/me").status)
                .describedAs("the lost key was replaced")
                .isEqualTo(401)
            assertThat(old.get("/me").status).isEqualTo(200)
            assertThat(new.get("/me").status).isEqualTo(200)
            assertThat(old.get("/me").status)
                .describedAs("over once the new one is used")
                .isEqualTo(401)
            assertThat(new.get("/me/sessions")["sessions"].size()).isEqualTo(1)
        }

        @Test
        fun `a session runs out, and renewing makes it last`() {
            createUser()
            val kept = signIn("mira").toClient()
            val forgotten = signIn("mira").toClient()
            server.clock.forward(Duration.ofDays(100))
            val renewed = kept.post("/auth/renew").toClient()
            server.clock.forward(Duration.ofDays(100))

            assertThat(renewed.get("/me").status).isEqualTo(200)
            assertThat(forgotten.get("/me").status).isEqualTo(401)
        }

        @Test
        fun `signing out ends this session only`() {
            createUser()
            val phone = signIn("mira").toClient()
            val tablet = signIn("mira").toClient()
            assertThat(phone.post("/auth/sign-out").status).isEqualTo(204)
            assertThat(phone.get("/me").status).isEqualTo(401)
            assertThat(tablet.get("/me").status).isEqualTo(200)
        }
    }

    @Nested
    inner class WhatIsSentAndStored {

        @Test
        fun `files can't be sent to other addresses than the one for pictures`() {
            for (path in listOf("/auth/sign-in", "/portfolio/sync", "/ingest/cards", "/ingest/images/")) {
                val answer =
                    Server.http.send(
                        HttpRequest
                            .newBuilder(
                                URI("http://localhost:${server.port}/api/v1$path"),
                            ).header("Content-Type", "Multipart/form-data; boundary=x")
                            .POST(HttpRequest.BodyPublishers.ofString("--x--"))
                            .build(),
                        HttpResponse.BodyHandlers.ofString(),
                    )
                assertThat(answer.statusCode()).describedAs(path).isEqualTo(415)
            }
        }

        @Test
        fun `keys are only stored as checksums, and passwords with Argon2id`() {
            createUser()
            val key = signIn("mira")["key"].asString()
            val stored =
                server.jdbcTemplate
                    .queryForList("SELECT * FROM session")
                    .toString() +
                    server.jdbcTemplate.queryForList("SELECT * FROM app_user")

            assertThat(stored)
                .doesNotContain(key)
                .doesNotContain(key.removePrefix("kps_"))
                .doesNotContain(password)
            assertThat(
                server.bean<UserService>().findUserByLogin("mira")!!.passwordHash,
            ).startsWith("\$argon2id\$v=19\$m=19456,t=2,p=1\$")
        }

        @Test
        fun `strange keys are refused`() {
            for (key in listOf(
                "",
                "kps_",
                "kpk_",
                "x",
                "kps_" + "a".repeat(43),
                "kps_" + "a".repeat(5000),
                "kps_' OR 1=1 --",
            )) {
                assertThat(Client(server, key).get("/me").status).isEqualTo(401)
            }
            assertThat(server.anonymous().get("/me").status).isEqualTo(401)
        }

        @Test
        fun `input that doesn't follow the contract is refused, without saying why in detail`() {
            for (body in listOf(
                "",
                "{",
                "[]",
                "{}",
                """{"login":"a","password":"b"}""",
                """{"login":"a","password":"b","device":"c","admin":true}""",
                """{"login":null,"password":"b","device":"c"}""",
            )) {
                val answer = server.anonymous().post("/auth/sign-in", body, wrong = true)
                assertThat(answer.status).describedAs(body).isEqualTo(400)
                assertThat(answer.text).doesNotContain("jackson").doesNotContain("Exception")
            }
        }

        @Test
        fun `a request that is too large is refused, also when it doesn't say how large it is`() {
            val large = ByteArray(300 * 1024) { ' '.code.toByte() }
            assertThat(
                postRaw(
                    "/auth/sign-in",
                    java.net.http.HttpRequest.BodyPublishers
                        .ofByteArray(large),
                ),
            ).isEqualTo(413)
            assertThat(
                postRaw(
                    "/auth/sign-in",
                    java.net.http.HttpRequest.BodyPublishers.ofInputStream {
                        large.inputStream()
                    },
                ),
            ).isEqualTo(413)
        }
    }
}
