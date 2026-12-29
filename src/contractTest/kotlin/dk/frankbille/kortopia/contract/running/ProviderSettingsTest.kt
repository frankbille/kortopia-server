package dk.frankbille.kortopia.contract.running

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.provider.BackofficeSignIn
import dk.frankbille.kortopia.contract.provider.PretendPerson
import dk.frankbille.kortopia.contract.provider.PretendProvider
import dk.frankbille.kortopia.contract.provider.ProviderSignIn
import dk.frankbille.kortopia.contract.server.TestServer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

/** The settings for signing in with a provider, what the server says about itself, and settings that are empty. */
class ProviderSettingsTest {

    private val provider = PretendProvider(givesRefreshTokens = true)
    private val kept = KeptAnswers()
    private val person = PretendPerson("settings", "rune", "rune@example.org", groups = listOf("moss-friends"))

    @AfterAll
    fun stop() {
        provider.close()
    }

    @Nested
    inner class Addresses {

        @Test
        fun `KORTOPIA_PUBLIC_URL is where the provider sends the browser back`() {
            val settings = provider.settings() + ("KORTOPIA_PUBLIC_URL" to "https://moss.example.org/")

            TestServer(settings = settings).use { server ->
                val start = ProviderSignIn(provider, person).start(server.anonymous())

                assertThat(query(start).getValue("redirect_uri"))
                    .isEqualTo("https://moss.example.org/api/v1/auth/oidc/main/callback")
            }
        }

        @Test
        fun `KORTOPIA_APP_REDIRECT is where the sign-in ends, also with a question in it`() {
            val settings = provider.settings() +
                ("KORTOPIA_APP_REDIRECT" to "https://app.example.org/done?from=kortopia")

            TestServer(settings = settings).use { server ->
                val signIn = ProviderSignIn(provider, person)
                signIn.start(server.anonymous())

                val back = signIn.comeBack(server.anonymous()).expect(302).header("Location")!!

                assertThat(back).startsWith("https://app.example.org/done?from=kortopia&code=")
                assertThat(back).endsWith("&state=${ProviderSignIn.STATE}")
            }
        }
    }

    @Nested
    inner class TheClient {

        @Test
        fun `KORTOPIA_OIDC_MAIN_CLIENTSECRET is what the server says to the provider`() {
            val settings = provider.settings() + ("KORTOPIA_OIDC_MAIN_CLIENTSECRET" to "not-the-secret")

            TestServer(settings = settings).use { server ->
                val signIn = ProviderSignIn(provider, person)
                signIn.start(server.anonymous())

                val back = signIn.comeBack(server.anonymous()).expect(302).header("Location")!!

                assertThat(back).contains("error=failed")
            }
        }

        @Test
        fun `KORTOPIA_OIDC_MAIN_NAME is the id when it isn't set`() {
            val settings = provider.settings() - "KORTOPIA_OIDC_MAIN_NAME"

            TestServer(settings = settings).use { server ->
                val providers = server.anonymous().get("/server").expect(200).json.get("providers")

                assertThat(providers.single().get("name").asString()).isEqualTo("main")
            }
        }

        @Test
        fun `there can be providers with other names than MAIN`() {
            PretendProvider().use { second ->
                val settings = named("MOSS", "Moss ID", provider) + named("FERN", "Fern ID", second) +
                    ("KORTOPIA_PUBLIC_URL" to PretendProvider.PUBLIC_URL)

                TestServer(settings = settings).use { server ->
                    val providers = server.anonymous().get("/server").expect(200).json.get("providers")
                    val start = server.anonymous()
                        .get(ProviderSignIn(second, person).startPath.replace("/main/", "/fern/"))
                        .expect(302)

                    assertThat(providers.values().map { "${it.get("id").asString()}: ${it.get("name").asString()}" })
                        .containsExactlyInAnyOrder("moss: Moss ID", "fern: Fern ID")
                    assertThat(start.header("Location")).startsWith(second.issuer)
                    assertThat(query(start).getValue("redirect_uri"))
                        .isEqualTo("${PretendProvider.PUBLIC_URL}/api/v1/auth/oidc/fern/callback")
                }
            }
        }

        private fun named(
            word: String,
            name: String,
            at: PretendProvider,
        ): Map<String, String> =
            mapOf(
                "KORTOPIA_OIDC_${word}_NAME" to name,
                "KORTOPIA_OIDC_${word}_ISSUER" to at.issuer,
                "KORTOPIA_OIDC_${word}_CLIENTID" to PretendProvider.CLIENT,
                "KORTOPIA_OIDC_${word}_CLIENTSECRET" to PretendProvider.SECRET,
            )
    }

    @Nested
    inner class Groups {

        private val usersGroup = provider.settings() + ("KORTOPIA_OIDC_MAIN_USERSGROUP" to "moss-friends")

        @Test
        fun `the server asks for the scope 'groups'`() {
            TestServer(settings = usersGroup).use { server ->
                val start = ProviderSignIn(provider, person).start(server.anonymous())

                assertThat(query(start).getValue("scope")).isEqualTo("openid email profile groups offline_access")
            }
        }

        @Test
        fun `KORTOPIA_OIDC_MAIN_GROUPSSCOPE is asked for instead, and is where the groups are read`() {
            val settings = usersGroup + ("KORTOPIA_OIDC_MAIN_GROUPSSCOPE" to "client_groups")

            TestServer(settings = settings).use { server ->
                val signIn = ProviderSignIn(provider, person)
                val start = signIn.start(server.anonymous())
                val code = signIn.code(signIn.comeBack(server.anonymous()))

                val answer = signIn.finish(server.anonymous(), code)

                assertThat(query(start).getValue("scope"))
                    .isEqualTo("openid email profile client_groups offline_access")
                // The pretend provider has them in 'groups', so the server finds none.
                assertThat(answer.expect(403).text("code")).isEqualTo("not_in_group")
            }
        }

        @Test
        fun `KORTOPIA_OIDC_MAIN_GROUPSCLAIM says where the groups are`() {
            val settings = usersGroup +
                ("KORTOPIA_OIDC_MAIN_GROUPSSCOPE" to "client_groups") +
                ("KORTOPIA_OIDC_MAIN_GROUPSCLAIM" to "groups")

            TestServer(settings = settings).use { server ->
                signInAnswer(server).expect(200)
            }
        }

        @Test
        fun `somebody stays signed in for 30 days without an answer from the provider`() {
            TestServer(settings = usersGroup).use { server ->
                assertLasts(signInAnswer(server), Duration.ofDays(30))
            }
        }

        @Test
        fun `KORTOPIA_GROUP_DAYS changes that`() {
            TestServer(settings = usersGroup + ("KORTOPIA_GROUP_DAYS" to "5")).use { server ->
                assertLasts(signInAnswer(server), Duration.ofDays(5))
            }
        }

        private fun signInAnswer(server: TestServer): Answer {
            val signIn = ProviderSignIn(provider, person)
            return signIn.finish(server.anonymous(), signIn.codeFor(server.anonymous()))
        }

        private fun assertLasts(
            session: Answer,
            days: Duration,
        ) {
            assertThat(session.expect(200).json.get("expiresAt").asLong())
                .isCloseTo(System.currentTimeMillis() + days.toMillis(), within(60_000L))
        }
    }

    @Nested
    inner class WhatTheServerSaysAboutItself {

        @Test
        fun `a server with nothing set up`() {
            TestServer().use { server ->
                val answer = server.anonymous().get("/server")

                hideTheVersion(answer)
                kept.compare("running/server-default", answer)
            }
        }

        @Test
        fun `a server with everything turned on`() {
            val settings = provider.settings() + BackofficeSignIn.settings + mapOf(
                "KORTOPIA_PUBLIC_CATALOG" to "true",
                "KORTOPIA_SIGN_UP" to "true",
                "KORTOPIA_TRUST_PROXY" to "true",
            )

            TestServer(settings = settings).use { server ->
                val answer = server.anonymous().get("/server")

                hideTheVersion(answer)
                kept.compare("running/server-everything", answer)
            }
        }

        /** It is another one in each build that is published. */
        private fun hideTheVersion(answer: Answer) {
            kept.call(answer.expect(200).text("version"), "the version")
        }
    }

    @Test
    fun `what docker-compose sends when nothing is filled in is as not set`() {
        // `${NAME:-default}` there is the default when nothing is filled in, and for most that is an empty value.
        val sent = Regex("""(?m)^ +(KORTOPIA_\w+): \$\{KORTOPIA_\w+:-([^}]*)}""")
            .findAll(Files.readString(Path.of("docker-compose.yml")))
            .associate { it.groupValues[1] to it.groupValues[2] }
        // The tests need an administrator, and no server in them asks the real bank.
        val ofTheTests = setOf("KORTOPIA_ADMIN_USERNAME", "KORTOPIA_ADMIN_PASSWORD", "KORTOPIA_EXCHANGE_RATES")
        val empty = sent.filterValues { it.isEmpty() }.keys - ofTheTests
        val filled = sent.filterValues { it.isNotEmpty() } - ofTheTests

        TestServer(settings = filled, emptyButSet = empty).use { server ->
            val about = server.anonymous().get("/server").expect(200)
            val session = server.anonymous().post(
                "/auth/sign-in",
                mapOf("login" to "keeper", "password" to TestServer.PASSWORD, "device" to "Keeper's phone"),
            )

            assertThat(empty).contains("KORTOPIA_ADMIN_EMAIL", "KORTOPIA_PUBLIC_URL", "KORTOPIA_OIDC_MAIN_ISSUER")
            assertThat(filled).containsKeys("KORTOPIA_PUBLIC_CATALOG", "KORTOPIA_GROUP_DAYS")
            assertThat(about.json.get("signUp").asBoolean()).isFalse()
            assertThat(about.json.get("publicCatalog").asBoolean()).isFalse()
            assertThat(about.json.get("providers")).isEmpty()
            assertThat(server.anonymous().get("/sets").status).isEqualTo(401)
            assertThat(server.anonymous().getAt("/backoffice").status).isEqualTo(401)
            assertThat(session.expect(200).json.get("expiresAt").asLong())
                .isCloseTo(System.currentTimeMillis() + Duration.ofDays(180).toMillis(), within(60_000L))
        }
    }

    private fun query(start: Answer): Map<String, String> =
        PretendProvider.query(start.header("Location")!!.substringAfter('?'))
}
