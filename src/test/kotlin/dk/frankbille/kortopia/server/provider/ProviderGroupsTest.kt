package dk.frankbille.kortopia.server.provider

import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.attemptlimit.AttemptLimitService
import dk.frankbille.kortopia.server.backoffice.Browser
import dk.frankbille.kortopia.server.key.Keys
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
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture

/** The provider's groups decide who may use the app and who may use the backoffice. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProviderGroupsTest {

    private lateinit var provider: FakeProvider

    private lateinit var server: Server

    private val verifier = "v".repeat(43)

    private val password = "seven green teapots"

    @BeforeAll
    fun start() {
        provider = FakeProvider()
        server =
            startServer(
                "--kortopia.oidc.home.users-group=users",
                "--kortopia.oidc.home.admins-group=admins",
                "--kortopia.oidc.home.groups-scope=app_groups",
            )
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
        server.reset()
        server.clock.now = Instant.now()
        provider.userInfo = null
    }

    private fun describePerson(
        name: String,
        vararg groups: String,
        claim: String = "app_groups",
    ) {
        provider.claims =
            mapOf(
                "sub" to "id-of-$name",
                "preferred_username" to name,
                "email" to "$name@example.org",
                "email_verified" to true,
                claim to groups.toList(),
            )
    }

    /** The code the app gets when the person comes back from the provider. */
    private fun fetchCode(at: Server = server): Map<String, String> {
        val start = at.anonymous().get("/auth/oidc/home/start?challenge=${Keys.hash(verifier)}&state=${"s".repeat(16)}")
        val cookie =
            start.headers
                .firstValue("Set-Cookie")
                .get()
                .substringBefore(';')
        val back = provider.approve(start.headers.firstValue("Location").get())
        val app =
            at.anonymous().get(
                "/auth/oidc/home/callback?state=${back["state"]}&code=${back["code"]}",
                "Cookie" to cookie,
            )
        return mapOf(
            "code" to
                FakeProvider
                    .parse(
                        app.headers
                            .firstValue("Location")
                            .get()
                            .substringAfter('?'),
                    ).getValue("code"),
            "verifier" to verifier,
        )
    }

    private fun signInToApp(at: Server = server): Answer =
        at.anonymous().post(
            "/auth/oidc/finish",
            fetchCode(at) + ("device" to "iPhone"),
        )

    private fun signInToBackoffice(at: Server = server) = Browser(at).also { it.signIn(provider) }

    private fun Browser.isIn() = get("/backoffice").status == 200

    private fun Answer.toClient(at: Server = server) = Client(at, get("key").asString())

    private fun Client.isIn() = get("/me").status == 200

    private fun signInWithPassword(login: String): Answer =
        server.anonymous().post("/auth/sign-in", mapOf("login" to login, "password" to password, "device" to "iPad"))

    private fun findUsernames() = server.bean<UserService>().findUsers().map { it.username } - Server.ADMIN

    @Test
    fun `who the provider doesn't know signs in with a password as before, and so does an administrator with one`() {
        val users = server.bean<UserService>()
        server.createUser("bo", password = password)
        val boss = server.createUser("boss", password = password, isAdministrator = true)
        val linked = signInWithPassword("boss").toClient()
        describePerson("boss", "users")

        assertThat(linked.post("/me/identities", fetchCode() + ("password" to password)).status).isEqualTo(200)

        describePerson("boss", "chess")
        signInToApp()
        server.clock.forward(Duration.ofDays(100))

        assertThat(signInWithPassword("bo").toClient().isIn()).isTrue()
        assertThat(linked.isIn()).isTrue()
        assertThat(signInWithPassword("boss").toClient().get("/admin/users").status).isEqualTo(200)

        val identity =
            linked
                .get("/me")["identities"]
                .single()
                .get("id")
                .asString()
        assertThat(
            linked.delete("/me/identities/$identity").status,
        ).describedAs("or the group wouldn't count once they are no longer an administrator").isEqualTo(409)

        server.createUser("next", password = password, isAdministrator = true)
        server.changeUser(boss.id, ChangeUserInput(administrator = false))

        assertThat(linked.isIn()).describedAs("no longer an administrator").isFalse()
    }

    @Nested
    inner class WhoGetsIn {

        @Test
        fun `each combination of groups opens what it should, and nothing else`() {
            for ((groups, app, backoffice) in listOf(
                Triple(listOf("users"), true, false),
                Triple(listOf("admins"), false, true),
                Triple(listOf("users", "admins", "chess"), true, true),
                Triple(listOf("chess"), false, false),
                Triple(listOf(), false, false),
                Triple(listOf("Users", "ADMINS", "users,admins", "users admins", ""), false, false),
            )) {
                server.reset()
                server.clock.now = Instant.now()
                describePerson("mira", *groups.toTypedArray())
                val answer = signInToApp()
                assertThat(answer.status)
                    .describedAs("$groups")
                    .isEqualTo(if (app) 200 else 403)
                if (!app) assertThat(answer["code"].asString()).isEqualTo("not_in_group")
                assertThat(
                    findUsernames(),
                ).describedAs("$groups").isEqualTo(if (app) listOf("mira") else emptyList<String>())
                assertThat(signInToBackoffice().isIn())
                    .describedAs("$groups")
                    .isEqualTo(backoffice)
            }
            assertThat(provider.scopes).containsExactly("openid", "email", "profile", "app_groups")
        }

        @Test
        fun `a user who was turned off stays out, whatever their groups are`() {
            describePerson("mira", "users", "admins")
            val id = signInToApp()["user"].get("id").asString()
            server.changeUser(id, ChangeUserInput(disabled = true))
            assertThat(signInToApp()["code"].asString()).isEqualTo("no_user")
            assertThat(signInToBackoffice().isIn()).isFalse()
            assertThat(findUsernames()).containsExactly("mira")
        }

        @Test
        fun `groups that aren't names are no answer`() {
            describePerson("mira", "users")
            val phone = signInToApp().toClient()
            provider.claims = provider.claims + ("app_groups" to listOf(mapOf("name" to "users"), "users"))
            assertThat(signInToApp()["code"].asString()).isEqualTo("not_in_group")
            assertThat(phone.isIn()).isTrue()
        }

        @Test
        fun `strange characters in a name do no harm`() {
            describePerson("mira", "users", "admins")
            provider.claims = provider.claims + ("preferred_username" to "mi\u0000ra\n")
            assertThat(signInToApp()["user"].get("username").asString()).isEqualTo("mira")
            assertThat(signInToBackoffice().get("/backoffice").html).contains("<span>mira</span>")
        }

        @Test
        fun `when the provider says nothing about groups nobody gets in, and nobody is signed out`() {
            describePerson("mira", "users")
            val phone = signInToApp().toClient()
            provider.claims = provider.claims - "app_groups"
            assertThat(signInToApp()["code"].asString()).isEqualTo("not_in_group")
            assertThat(phone.isIn()).isTrue()
        }

        @Test
        fun `groups that are only in the user info count, when they are about the same person`() {
            describePerson("mira")
            provider.claims = provider.claims - "app_groups"
            provider.userInfo = mapOf("sub" to "id-of-bo", "app_groups" to listOf("users"))

            assertThat(signInToApp().status).isEqualTo(403)

            provider.userInfo =
                mapOf(
                    "sub" to "id-of-mira",
                    "app_groups" to listOf("users"),
                    "email" to "another@example.org",
                    "email_verified" to true,
                )
            val mira = signInToApp()

            assertThat(mira.status).isEqualTo(200)
            assertThat(
                mira["user"].get("email").asString(),
            ).describedAs("the token has said it already").isEqualTo("mira@example.org")

            describePerson("mira", "chess")
            assertThat(signInToApp().status)
                .describedAs("the token has said it already")
                .isEqualTo(403)

            provider.claims = provider.claims + ("app_groups" to "users")
            assertThat(signInToApp().status).describedAs("one group as a text").isEqualTo(200)
        }
    }

    @Nested
    inner class TheirUser {

        @Test
        fun `the first time makes a user, who isn't an administrator of the API, and the next time finds it`() {
            describePerson("mira", "users", "admins")
            val first = signInToApp()
            assertThat(first["user"].get("username").asString()).isEqualTo("mira")
            assertThat(first["user"].get("administrator").asBoolean()).isFalse()
            assertThat(first.toClient().get("/admin/users").status).isEqualTo(403)
            assertThat(signInToApp()["user"].get("id")).isEqualTo(first["user"].get("id"))
        }

        @Test
        fun `two devices that come for the first time together get the same user`() {
            // Many times, as it depends on who comes in between whom. PostgreSQL lets them write at the same time.
            val names = (1..15).map { "mira$it" }
            for (name in names) {
                server.bean<AttemptLimitService>().forgetAll()
                describePerson(name, "users")
                val codes = (1..4).map { fetchCode() }
                val answers =
                    codes
                        .map {
                            CompletableFuture.supplyAsync {
                                server.anonymous().post(
                                    "/auth/oidc/finish",
                                    it + ("device" to "x"),
                                )
                            }
                        }.map { it.get() }
                assertThat(answers.map { it.status }).describedAs(name).containsOnly(200)
                assertThat(answers.map { it["user"].get("id").asString() }.toSet())
                    .describedAs(name)
                    .hasSize(1)
            }

            assertThat(findUsernames()).containsExactlyInAnyOrderElementsOf(names)
        }

        @Test
        fun `somebody who has a user already keeps it, and what is in it`() {
            val users = server.bean<UserService>()
            val mira = server.createUser("mira", email = "mira@example.org", password = password, isEmailTrusted = true)
            Phone(server.signedIn("mira")).let { assertThat(it.sync(add())).isEmpty() }
            describePerson("mira", "users")
            val signedIn = signInToApp()

            assertThat(signedIn["user"].get("id").asString()).isEqualTo(mira.id)

            val phone = Phone(signedIn.toClient())
            phone.sync()

            assertThat(phone.copies).hasSize(1)
            assertThat(findUsernames()).containsExactly("mira")
        }

        @Test
        fun `somebody who isn't in the group can't be added to a user`() {
            val users = server.bean<UserService>()
            server.createUser("bo", password = password)
            val bo = signInWithPassword("bo").toClient()
            describePerson("mira", "admins")

            assertThat(
                bo.post("/me/identities", fetchCode() + ("password" to password))["code"].asString(),
            ).isEqualTo("not_in_group")
            assertThat(bo.isIn()).isTrue()
        }

        @Test
        fun `somebody who was turned off before they ever came with the provider doesn't get a new user`() {
            val users = server.bean<UserService>()
            val mira = server.createUser("mira", email = "mira@example.org", isEmailTrusted = true)
            server.changeUser(mira.id, ChangeUserInput(disabled = true))
            describePerson("mira", "users")
            assertThat(signInToApp()["code"].asString()).isEqualTo("no_user")
            assertThat(findUsernames()).containsExactly("mira")
        }

        @Test
        fun `somebody with a password isn't given a second and empty user, but adds the provider to their own`() {
            val users = server.bean<UserService>()
            server.createUser("mira", password = password)
            server.createUser(
                "chief",
                email = "bo@example.org",
                password = password,
                isAdministrator = true,
                isEmailTrusted = true,
            )
            for (name in listOf("mira", "bo")) {
                describePerson(name, "users")
                assertThat(signInToApp()["code"].asString())
                    .describedAs(name)
                    .isEqualTo("no_user")
            }
            describePerson("mira", "users")
            val mine = signInWithPassword("mira").toClient()

            assertThat(Phone(mine).sync(add())).isEmpty()
            assertThat(mine.post("/me/identities", fetchCode() + ("password" to password)).status).isEqualTo(200)

            val phone = Phone(signInToApp().toClient())
            phone.sync()

            assertThat(phone.copies).hasSize(1)

            // Another person with the same name, now that it is known who the first one is.
            provider.claims = provider.claims + mapOf("sub" to "another", "email" to "another@example.org")
            assertThat(signInToApp()["user"].get("username").asString()).isEqualTo("mira2")
        }

        @Test
        fun `an email that isn't verified still shows that there may be a user already`() {
            val users = server.bean<UserService>()
            val mira = server.createUser("mira", email = "mira@example.org", isEmailTrusted = true)
            server.changeUser(mira.id, ChangeUserInput(disabled = true))
            describePerson("mira", "users")
            provider.claims = provider.claims + mapOf("preferred_username" to "other", "email_verified" to false)

            assertThat(signInToApp()["code"].asString()).isEqualTo("no_user")
            assertThat(findUsernames()).containsExactly("mira")
        }

        @Test
        fun `an account made again at the provider gets its portfolio back with an administrator's help`() {
            describePerson("mira", "users")
            val first = signInToApp()
            val id = first["user"].get("id").asString()

            assertThat(Phone(first.toClient()).sync(add())).isEmpty()

            provider.claims = provider.claims + ("sub" to "made-again")
            assertThat(signInToApp()["code"].asString()).isEqualTo("no_user")

            val path = "/admin/users/$id/identities"
            assertThat(server.anonymous().delete(path).status).isEqualTo(401)
            assertThat(first.toClient().delete(path).status).isEqualTo(403)

            val chief = server.admin()
            assertThat(chief.delete("/admin/users/nobody/identities").status).isEqualTo(404)
            assertThat(chief.patch("/admin/users/$id", mapOf("email" to "mira@example.org")).status).isEqualTo(200)
            assertThat(signInToApp()["code"].asString())
                .describedAs("the old one is in the way")
                .isEqualTo("no_user")
            assertThat(chief.delete(path).status).isEqualTo(204)
            assertThat(first.toClient().isIn()).isFalse()

            val phone = Phone(signInToApp().toClient())
            phone.sync()

            assertThat(phone.copies).hasSize(1)
            assertThat(findUsernames()).containsExactly("mira")
        }
    }

    @Nested
    inner class BeingTakenOut {

        @Test
        fun `the app asks the provider again after 30 days, and one device is enough for all`() {
            describePerson("mira", "users")
            val first = signInToApp()
            val phone = first.toClient()
            val month = Duration.ofDays(30).toMillis()

            assertThat(first["expiresAt"].asLong()).isEqualTo(server.clock.millis() + month)

            server.clock.forward(Duration.ofDays(20))
            val renewed = phone.post("/auth/renew")

            assertThat(
                renewed["expiresAt"].asLong(),
            ).describedAs("renewing doesn't ask the provider").isEqualTo(first["expiresAt"].asLong())

            val tablet = signInToApp().toClient()
            val kept = renewed.toClient()
            server.clock.forward(Duration.ofDays(20))

            assertThat(kept.isIn()).isTrue()
            assertThat(
                kept
                    .get("/me/sessions")["sessions"]
                    .toList()
                    .map { it.get("expiresAt").asLong() }
                    .toSet(),
            ).containsExactly(server.clock.millis() + month - Duration.ofDays(20).toMillis())

            server.clock.forward(Duration.ofDays(10))
            assertThat(kept.isIn()).isFalse()
            assertThat(tablet.isIn()).isFalse()

            signInToApp()
            assertThat(tablet.isIn()).isTrue()
        }

        @Test
        fun `a password isn't a way around the group`() {
            describePerson("mira", "users")
            val phone = signInToApp().toClient()

            assertThat(phone.put("/me/password", mapOf("new" to password)).status).isEqualTo(204)
            assertThat(signInWithPassword("mira").toClient().isIn()).isTrue()

            val identity =
                phone
                    .get("/me")["identities"]
                    .single()
                    .get("id")
                    .asString()
            val refused = phone.delete("/me/identities/$identity")

            assertThat(refused.status)
                .describedAs("or they would no longer be known by the provider")
                .isEqualTo(409)
            assertThat(refused["code"].asString()).isEqualTo("provider_decides")

            val other = signInWithPassword("mira").toClient()

            describePerson("mira", "chess")
            signInToApp()

            assertThat(other.isIn()).isFalse()
            assertThat(signInWithPassword("mira")["code"].asString()).isEqualTo("use_provider")

            // Nor when the provider never gets to say it, because they don't come back there.
            describePerson("mira", "users")
            signInToApp()
            server.clock.forward(Duration.ofDays(31))

            assertThat(signInWithPassword("mira")["code"].asString()).isEqualTo("use_provider")
        }

        @Test
        fun `an administrator without a password isn't cut off from the provider`() {
            describePerson("mira", "users")
            val id = signInToApp()["user"].get("id").asString()
            server.changeUser(id, ChangeUserInput(administrator = true))
            assertThat(server.admin().delete("/admin/users/$id/identities")["code"].asString()).isEqualTo("last_way_in")
            assertThat(signInToApp().status).isEqualTo(200)
        }

        @Test
        fun `a code from before somebody was taken out is worth nothing`() {
            describePerson("mira", "users")
            val before = fetchCode()
            describePerson("mira", "chess")
            signInToApp()
            assertThat(server.anonymous().post("/auth/oidc/finish", before + ("device" to "x")).status).isEqualTo(400)
            assertThat(findUsernames()).isEmpty()
        }

        @Test
        fun `taken out of the group is out as soon as the provider says so, and back in it has the same portfolio`() {
            describePerson("mira", "users", "admins")
            val phone = signInToApp().toClient()
            val tablet = signInToApp().toClient()

            assertThat(Phone(phone).sync(add())).isEmpty()

            describePerson("bo", "users")
            val bo = signInToApp().toClient()
            describePerson("mira", "admins")

            // Signing in to the backoffice is enough to be found out.
            assertThat(signInToBackoffice().isIn()).isTrue()
            assertThat(phone.isIn()).isFalse()
            assertThat(tablet.isIn()).isFalse()
            assertThat(bo.isIn()).isTrue()
            assertThat(signInToApp()["code"].asString()).isEqualTo("not_in_group")

            describePerson("mira", "users")
            val back = Phone(signInToApp().toClient())
            back.sync()

            assertThat(back.copies).hasSize(1)
            assertThat(phone.isIn()).describedAs("what was ended stays ended").isFalse()
        }
    }

    @Nested
    inner class Settings {

        @Test
        fun `with only the group for administrators, the app works as before`() {
            startServer("--kortopia.oidc.home.admins-group=admins").use { half ->
                half.clock.now = Instant.now()
                describePerson("mira", "admins", claim = "groups")
                assertThat(signInToApp(half)["code"].asString()).isEqualTo("no_user")
                assertThat(signInToBackoffice(half).isIn()).isTrue()
                assertThat(provider.scopes).contains("groups")
                half.createUser("mira", email = "mira@example.org", password = password, isEmailTrusted = true)
                describePerson("mira", "chess", claim = "groups")
                val phone = signInToApp(half)
                assertThat(phone.status).isEqualTo(200)
                half.clock.forward(Duration.ofDays(100))
                assertThat(phone.toClient(half).isIn()).isTrue()
            }
        }

        @Test
        fun `without the settings nothing is asked, and nothing is different`() {
            startServer().use { plain ->
                plain.clock.now = Instant.now()
                describePerson("mira", "users", "admins")
                assertThat(signInToApp(plain)["code"].asString()).isEqualTo("no_user")
                assertThat(provider.scopes).containsExactly("openid", "email", "profile")
                plain.createUser("mira", email = "mira@example.org", isEmailTrusted = true)
                val phone = signInToApp(plain)
                assertThat(
                    phone["expiresAt"].asLong(),
                ).isEqualTo(plain.clock.millis() + Duration.ofDays(180).toMillis())
                plain.clock.forward(Duration.ofDays(100))
                assertThat(phone.toClient(plain).isIn()).isTrue()
            }
        }
    }
}
