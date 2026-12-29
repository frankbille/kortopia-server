package dk.frankbille.kortopia.contract.running

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.Drawings
import dk.frankbille.kortopia.contract.world.MossHollow
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

/** What each setting in README.md does, but for those about a provider, which are in [ProviderSettingsTest]. */
class SettingsTest {

    @Nested
    inner class DataFolder {

        @Test
        fun `pictures are saved in the folder of KORTOPIA_DATA_DIR`() {
            val folder = Files.createTempDirectory("kortopia-contract-pictures")

            TestServer(settings = mapOf("KORTOPIA_DATA_DIR" to folder.toString())).use { server ->
                val deliverer = server.newDeliverer()
                MossHollow.deliverCards(deliverer)
                deliverer.deliverPictures(listOf("large:en/moss1-001" to Drawings.png(120))).expect(200)

                assertThat(files(folder)).isNotEmpty()
                assertThat(files(server.dataFolder)).isEmpty()
            }

            folder.toFile().deleteRecursively()
        }

        private fun files(folder: Path): List<Path> =
            Files.walk(folder).use { paths -> paths.filter(Files::isRegularFile).toList() }
    }

    @Nested
    inner class TheFirstAdministrator {

        @Test
        fun `KORTOPIA_ADMIN_EMAIL is their email`() {
            val settings = mapOf("KORTOPIA_ADMIN_EMAIL" to "keeper@example.org")

            TestServer(settings = settings).use { server ->
                val user = server.anonymous()
                    .signIn("keeper@example.org", TestServer.PASSWORD, "Keeper's phone")
                    .get("/me")

                assertThat(user.text("username")).isEqualTo(TestServer.ADMINISTRATOR)
                assertThat(user.json.get("administrator").asBoolean()).isTrue()
            }
        }

        @Test
        fun `the settings do nothing when there are users already`() {
            // The server reads this map again at its next start.
            val settings = mutableMapOf<String, String>()
            TestServer(settings = settings).use { server ->
                settings["KORTOPIA_ADMIN_USERNAME"] = "another"
                settings["KORTOPIA_ADMIN_PASSWORD"] = "quite another long sentence"

                server.startAgain()

                assertThat(signInStatus(server.anonymous(), "another", "quite another long sentence")).isEqualTo(401)
                assertThat(signInStatus(server.anonymous(), "keeper", TestServer.PASSWORD)).isEqualTo(200)
                assertThat(server.database.value("SELECT COUNT(*)::int FROM app_user")).isEqualTo(1)
            }
        }

        @Test
        fun `they aren't needed when there are users already`() {
            val settings = mutableMapOf<String, String>()
            TestServer(settings = settings).use { server ->
                settings["KORTOPIA_ADMIN_USERNAME"] = ""
                settings["KORTOPIA_ADMIN_PASSWORD"] = ""

                server.startAgain()

                server.administrator().get("/me").expect(200)
            }
        }
    }

    @Nested
    inner class WhoMayDoWhat {

        @Test
        fun `by default only signed-in users read cards, and nobody makes a user`() {
            TestServer().use { server ->
                val signUp = signUp(server)

                assertThat(server.anonymous().get("/sets").status).isEqualTo(401)
                assertThat(signUp.status).isEqualTo(403)
                assertThat(signUp.text("code")).isEqualTo("sign_up_off")
            }
        }

        @Test
        fun `KORTOPIA_PUBLIC_CATALOG lets anybody read cards`() {
            TestServer(settings = mapOf("KORTOPIA_PUBLIC_CATALOG" to "true")).use { server ->
                server.anonymous().get("/sets").expect(200)
                server.anonymous().get("/changes/cards").expect(200)
                server.anonymous().get("/me").expect(401)
            }
        }

        @Test
        fun `KORTOPIA_SIGN_UP lets anybody make a user`() {
            TestServer(settings = mapOf("KORTOPIA_SIGN_UP" to "true")).use { server ->
                signUp(server).expect(200)
            }
        }

        private fun signUp(server: TestServer): Answer =
            server.anonymous().post(
                "/auth/sign-up",
                mapOf("username" to "newcomer", "password" to TestServer.PASSWORD, "device" to "New phone"),
            )
    }

    @Nested
    inner class BehindAProxy {

        @Test
        fun `with KORTOPIA_TRUST_PROXY each address the proxy tells of has its own attempts`() {
            TestServer(settings = mapOf("KORTOPIA_TRUST_PROXY" to "true")).use { server ->
                useUpTheAttempts(server, "203.0.113.1")

                assertThat(wrongSignIn(server, "203.0.113.1")).isEqualTo(429)
                assertThat(wrongSignIn(server, "203.0.113.2")).isEqualTo(401)
            }
        }

        @Test
        fun `without it, what the request says about its address isn't believed`() {
            TestServer().use { server ->
                useUpTheAttempts(server, "203.0.113.1")

                assertThat(wrongSignIn(server, "203.0.113.2")).isEqualTo(429)
            }
        }

        /** An address may try 10 times for one user. */
        private fun useUpTheAttempts(
            server: TestServer,
            address: String,
        ) {
            repeat(10) {
                assertThat(wrongSignIn(server, address)).isEqualTo(401)
            }
        }

        private fun wrongSignIn(
            server: TestServer,
            address: String,
        ): Int =
            signInStatus(server.anonymous().with("X-Forwarded-For", address), "keeper", "not the password at all")
    }

    @Nested
    inner class HowLongSomebodyStaysSignedIn {

        @Test
        fun `it is 180 days by default`() {
            TestServer().use { server ->
                assertLasts(server, Duration.ofDays(180))
            }
        }

        @Test
        fun `KORTOPIA_SESSION_DAYS changes it`() {
            TestServer(settings = mapOf("KORTOPIA_SESSION_DAYS" to "7")).use { server ->
                assertLasts(server, Duration.ofDays(7))
            }
        }

        private fun assertLasts(
            server: TestServer,
            days: Duration,
        ) {
            val session = server.anonymous().post(
                "/auth/sign-in",
                mapOf("login" to "keeper", "password" to TestServer.PASSWORD, "device" to "Keeper's phone"),
            )

            assertThat(session.expect(200).json.get("expiresAt").asLong())
                .isCloseTo(System.currentTimeMillis() + days.toMillis(), within(60_000L))
        }
    }

    private fun signInStatus(
        client: Client,
        login: String,
        password: String,
    ): Int =
        client.post("/auth/sign-in", mapOf("login" to login, "password" to password, "device" to "A phone")).status
}
