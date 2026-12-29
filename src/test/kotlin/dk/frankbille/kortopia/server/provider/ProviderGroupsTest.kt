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
import dk.frankbille.kortopia.server.useradministration.ChangeUserInput
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/** The provider's groups decide who may use the app and who may use the backoffice. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class GroupsTest {
    private lateinit var provider: FakeProvider
    private lateinit var server: Server
    private val verifier = "v".repeat(43)
    private val password = "seven green teapots"

    @BeforeAll
    fun start() {
        provider = FakeProvider()
        server = server("--kortopia.oidc.home.users-group=users", "--kortopia.oidc.home.admins-group=admins", "--kortopia.oidc.home.groups-scope=app_groups")
    }

    private fun server(vararg more: String) = Server(
        "--kortopia.public-url=http://localhost:1", "--kortopia.oidc.home.issuer=${provider.issuer}", "--kortopia.oidc.home.client-id=${FakeProvider.CLIENT}", *more,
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

    private fun person(name: String, vararg groups: String, claim: String = "app_groups") {
        provider.claims = mapOf(
            "sub" to "id-of-$name", "preferred_username" to name, "email" to "$name@example.org", "email_verified" to true, claim to groups.toList(),
        )
    }

    /** The code the app gets when the person comes back from the provider. */
    private fun code(at: Server = server): Map<String, String> {
        val start = at.anonymous().get("/auth/oidc/home/start?challenge=${Keys.hash(verifier)}&state=${"s".repeat(16)}")
        val cookie = start.headers.firstValue("Set-Cookie").get().substringBefore(';')
        val back = provider.approve(start.headers.firstValue("Location").get())
        val app = at.anonymous().get("/auth/oidc/home/callback?state=${back["state"]}&code=${back["code"]}", "Cookie" to cookie)
        return mapOf("code" to FakeProvider.parse(app.headers.firstValue("Location").get().substringAfter('?')).getValue("code"), "verifier" to verifier)
    }

    private fun toApp(at: Server = server): Answer = at.anonymous().post("/auth/oidc/finish", code(at) + ("device" to "iPhone"))
    private fun toBackoffice(at: Server = server) = Browser(at).also { it.signIn(provider) }
    private fun Browser.isIn() = get("/backoffice").status == 200
    private fun Answer.client(at: Server = server) = Client(at, get("key").asString())
    private fun Client.isIn() = get("/me").status == 200
    private fun withPassword(login: String): Answer =
        server.anonymous().post("/auth/sign-in", mapOf("login" to login, "password" to password, "device" to "iPad"))

    private fun usernames() = server.bean<UserService>().findUsers().map { it.username } - Server.ADMIN

    @Test
    fun `each combination of groups opens what it should, and nothing else`() {
        for ((groups, app, backoffice) in listOf(
            Triple(listOf("users"), true, false), Triple(listOf("admins"), false, true), Triple(listOf("users", "admins", "chess"), true, true),
            Triple(listOf("chess"), false, false), Triple(listOf(), false, false), Triple(listOf("Users", "ADMINS", "users,admins", "users admins", ""), false, false),
        )) {
            server.reset()
            server.clock.now = Instant.now()
            person("mira", *groups.toTypedArray())
            val answer = toApp()
            assertThat(answer.status).describedAs("$groups").isEqualTo(if (app) 200 else 403)
            if (!app) assertThat(answer["code"].asString()).isEqualTo("not_in_group")
            assertThat(usernames()).describedAs("$groups").isEqualTo(if (app) listOf("mira") else emptyList<String>())
            assertThat(toBackoffice().isIn()).describedAs("$groups").isEqualTo(backoffice)
        }
        assertThat(provider.scopes).containsExactly("openid", "email", "profile", "app_groups")
    }

    @Test
    fun `the first time makes a user, who isn't an administrator of the API, and the next time finds it`() {
        person("mira", "users", "admins")
        val first = toApp()
        assertThat(first["user"].get("username").asString()).isEqualTo("mira")
        assertThat(first["user"].get("administrator").asBoolean()).isFalse()
        assertThat(first.client().get("/admin/users").status).isEqualTo(403)
        assertThat(toApp()["user"].get("id")).isEqualTo(first["user"].get("id"))
    }

    @Test
    fun `two devices that come for the first time together get the same user`() {
        // Many times, as it depends on who comes in between whom. PostgreSQL lets them write at the same time.
        val names = (1..15).map { "mira$it" }
        for (name in names) {
            server.bean<AttemptLimitService>().forgetAll()
            person(name, "users")
            val codes = (1..4).map { code() }
            val answers = codes.map { CompletableFuture.supplyAsync { server.anonymous().post("/auth/oidc/finish", it + ("device" to "x")) } }.map { it.get() }
            assertThat(answers.map { it.status }).describedAs(name).containsOnly(200)
            assertThat(answers.map { it["user"].get("id").asString() }.toSet()).describedAs(name).hasSize(1)
        }
        assertThat(usernames()).containsExactlyInAnyOrderElementsOf(names)
    }

    @Test
    fun `somebody who has a user already keeps it, and what is in it`() {
        val users = server.bean<UserService>()
        val mira = server.createUser("mira", email = "mira@example.org", password = password, isEmailTrusted = true)
        Phone(server.signedIn("mira")).let { assertThat(it.sync(add())).isEmpty() }
        person("mira", "users")
        val signedIn = toApp()
        assertThat(signedIn["user"].get("id").asString()).isEqualTo(mira.id)
        val phone = Phone(signedIn.client())
        phone.sync()
        assertThat(phone.copies).hasSize(1)
        assertThat(usernames()).containsExactly("mira")
    }

    @Test
    fun `somebody taken out of the group is out as soon as the provider says so, and gets the same portfolio when they are back`() {
        person("mira", "users", "admins")
        val phone = toApp().client()
        val tablet = toApp().client()
        assertThat(Phone(phone).sync(add())).isEmpty()
        person("bo", "users")
        val bo = toApp().client()
        person("mira", "admins")
        // Signing in to the backoffice is enough to be found out.
        assertThat(toBackoffice().isIn()).isTrue()
        assertThat(phone.isIn()).isFalse()
        assertThat(tablet.isIn()).isFalse()
        assertThat(bo.isIn()).isTrue()
        assertThat(toApp()["code"].asString()).isEqualTo("not_in_group")
        person("mira", "users")
        val back = Phone(toApp().client())
        back.sync()
        assertThat(back.copies).hasSize(1)
        assertThat(phone.isIn()).describedAs("what was ended stays ended").isFalse()
    }

    @Test
    fun `the app asks the provider again after 30 days, and one device is enough for all`() {
        person("mira", "users")
        val first = toApp()
        val phone = first.client()
        val month = Duration.ofDays(30).toMillis()
        assertThat(first["expiresAt"].asLong()).isEqualTo(server.clock.millis() + month)
        server.clock.forward(Duration.ofDays(20))
        val renewed = phone.post("/auth/renew")
        assertThat(renewed["expiresAt"].asLong()).describedAs("renewing doesn't ask the provider").isEqualTo(first["expiresAt"].asLong())
        val tablet = toApp().client()
        val kept = renewed.client()
        server.clock.forward(Duration.ofDays(20))
        assertThat(kept.isIn()).isTrue()
        assertThat(kept.get("/me/sessions")["sessions"].toList().map { it.get("expiresAt").asLong() }.toSet())
            .containsExactly(server.clock.millis() + month - Duration.ofDays(20).toMillis())
        server.clock.forward(Duration.ofDays(10))
        assertThat(kept.isIn()).isFalse()
        assertThat(tablet.isIn()).isFalse()
        toApp()
        assertThat(tablet.isIn()).isTrue()
    }

    @Test
    fun `a password isn't a way around the group`() {
        person("mira", "users")
        val phone = toApp().client()
        assertThat(phone.put("/me/password", mapOf("new" to password)).status).isEqualTo(204)
        assertThat(withPassword("mira").client().isIn()).isTrue()
        val identity = phone.get("/me")["identities"].single().get("id").asString()
        val refused = phone.delete("/me/identities/$identity")
        assertThat(refused.status).describedAs("or they would no longer be known by the provider").isEqualTo(409)
        assertThat(refused["code"].asString()).isEqualTo("provider_decides")
        val other = withPassword("mira").client()

        person("mira", "chess")
        toApp()
        assertThat(other.isIn()).isFalse()
        assertThat(withPassword("mira")["code"].asString()).isEqualTo("use_provider")

        // Nor when the provider never gets to say it, because they don't come back there.
        person("mira", "users")
        toApp()
        server.clock.forward(Duration.ofDays(31))
        assertThat(withPassword("mira")["code"].asString()).isEqualTo("use_provider")
    }

    @Test
    fun `who the provider doesn't know signs in with a password as before, and so does an administrator with one`() {
        val users = server.bean<UserService>()
        server.createUser("bo", password = password)
        val boss = server.createUser("boss", password = password, isAdministrator = true)
        val linked = withPassword("boss").client()
        person("boss", "users")
        assertThat(linked.post("/me/identities", code() + ("password" to password)).status).isEqualTo(200)
        person("boss", "chess")
        toApp()
        server.clock.forward(Duration.ofDays(100))
        assertThat(withPassword("bo").client().isIn()).isTrue()
        assertThat(linked.isIn()).isTrue()
        assertThat(withPassword("boss").client().get("/admin/users").status).isEqualTo(200)
        val identity = linked.get("/me")["identities"].single().get("id").asString()
        assertThat(linked.delete("/me/identities/$identity").status).describedAs("or the group wouldn't count once they are no longer an administrator").isEqualTo(409)
        server.createUser("next", password = password, isAdministrator = true)
        server.changeUser(boss.id, ChangeUserInput(administrator = false))
        assertThat(linked.isIn()).describedAs("no longer an administrator").isFalse()
    }

    @Test
    fun `somebody who isn't in the group can't be added to a user`() {
        val users = server.bean<UserService>()
        server.createUser("bo", password = password)
        val bo = withPassword("bo").client()
        person("mira", "admins")
        assertThat(bo.post("/me/identities", code() + ("password" to password))["code"].asString()).isEqualTo("not_in_group")
        assertThat(bo.isIn()).isTrue()
    }

    @Test
    fun `a user who was turned off stays out, whatever their groups are`() {
        person("mira", "users", "admins")
        val id = toApp()["user"].get("id").asString()
        server.changeUser(id, ChangeUserInput(disabled = true))
        assertThat(toApp()["code"].asString()).isEqualTo("no_user")
        assertThat(toBackoffice().isIn()).isFalse()
        assertThat(usernames()).containsExactly("mira")
    }

    @Test
    fun `somebody who was turned off before they ever came with the provider doesn't get a new user`() {
        val users = server.bean<UserService>()
        val mira = server.createUser("mira", email = "mira@example.org", isEmailTrusted = true)
        server.changeUser(mira.id, ChangeUserInput(disabled = true))
        person("mira", "users")
        assertThat(toApp()["code"].asString()).isEqualTo("no_user")
        assertThat(usernames()).containsExactly("mira")
    }

    @Test
    fun `somebody with a password isn't given a second and empty user, but adds the provider to their own`() {
        val users = server.bean<UserService>()
        server.createUser("mira", password = password)
        server.createUser("chief", email = "bo@example.org", password = password, isAdministrator = true, isEmailTrusted = true)
        for (name in listOf("mira", "bo")) {
            person(name, "users")
            assertThat(toApp()["code"].asString()).describedAs(name).isEqualTo("no_user")
        }
        person("mira", "users")
        val mine = withPassword("mira").client()
        assertThat(Phone(mine).sync(add())).isEmpty()
        assertThat(mine.post("/me/identities", code() + ("password" to password)).status).isEqualTo(200)
        val phone = Phone(toApp().client())
        phone.sync()
        assertThat(phone.copies).hasSize(1)
        // Another person with the same name, now that it is known who the first one is.
        provider.claims = provider.claims + mapOf("sub" to "another", "email" to "another@example.org")
        assertThat(toApp()["user"].get("username").asString()).isEqualTo("mira2")
    }

    @Test
    fun `somebody whose account at the provider was made again gets their portfolio back with an administrator's help`() {
        person("mira", "users")
        val first = toApp()
        val id = first["user"].get("id").asString()
        assertThat(Phone(first.client()).sync(add())).isEmpty()
        provider.claims = provider.claims + ("sub" to "made-again")
        assertThat(toApp()["code"].asString()).isEqualTo("no_user")

        val path = "/admin/users/$id/identities"
        assertThat(server.anonymous().delete(path).status).isEqualTo(401)
        assertThat(first.client().delete(path).status).isEqualTo(403)
        val chief = server.admin()
        assertThat(chief.delete("/admin/users/nobody/identities").status).isEqualTo(404)
        assertThat(chief.patch("/admin/users/$id", mapOf("email" to "mira@example.org")).status).isEqualTo(200)
        assertThat(toApp()["code"].asString()).describedAs("the old one is in the way").isEqualTo("no_user")
        assertThat(chief.delete(path).status).isEqualTo(204)
        assertThat(first.client().isIn()).isFalse()

        val phone = Phone(toApp().client())
        phone.sync()
        assertThat(phone.copies).hasSize(1)
        assertThat(usernames()).containsExactly("mira")
    }

    @Test
    fun `an administrator without a password isn't cut off from the provider`() {
        person("mira", "users")
        val id = toApp()["user"].get("id").asString()
        server.changeUser(id, ChangeUserInput(administrator = true))
        assertThat(server.admin().delete("/admin/users/$id/identities")["code"].asString()).isEqualTo("last_way_in")
        assertThat(toApp().status).isEqualTo(200)
    }

    @Test
    fun `an email that isn't verified still shows that there may be a user already`() {
        val users = server.bean<UserService>()
        val mira = server.createUser("mira", email = "mira@example.org", isEmailTrusted = true)
        server.changeUser(mira.id, ChangeUserInput(disabled = true))
        person("mira", "users")
        provider.claims = provider.claims + mapOf("preferred_username" to "other", "email_verified" to false)
        assertThat(toApp()["code"].asString()).isEqualTo("no_user")
        assertThat(usernames()).containsExactly("mira")
    }

    @Test
    fun `a code from before somebody was taken out is worth nothing`() {
        person("mira", "users")
        val before = code()
        person("mira", "chess")
        toApp()
        assertThat(server.anonymous().post("/auth/oidc/finish", before + ("device" to "x")).status).isEqualTo(400)
        assertThat(usernames()).isEmpty()
    }

    @Test
    fun `groups that aren't names are no answer`() {
        person("mira", "users")
        val phone = toApp().client()
        provider.claims = provider.claims + ("app_groups" to listOf(mapOf("name" to "users"), "users"))
        assertThat(toApp()["code"].asString()).isEqualTo("not_in_group")
        assertThat(phone.isIn()).isTrue()
    }

    @Test
    fun `strange characters in a name do no harm`() {
        person("mira", "users", "admins")
        provider.claims = provider.claims + ("preferred_username" to "mi\u0000ra\n")
        assertThat(toApp()["user"].get("username").asString()).isEqualTo("mira")
        assertThat(toBackoffice().get("/backoffice").html).contains("<span>mira</span>")
    }

    @Test
    fun `when the provider says nothing about groups nobody gets in, and nobody is signed out`() {
        person("mira", "users")
        val phone = toApp().client()
        provider.claims = provider.claims - "app_groups"
        assertThat(toApp()["code"].asString()).isEqualTo("not_in_group")
        assertThat(phone.isIn()).isTrue()
    }

    @Test
    fun `groups that are only in the user info count, when they are about the same person`() {
        person("mira")
        provider.claims = provider.claims - "app_groups"
        provider.userInfo = mapOf("sub" to "id-of-bo", "app_groups" to listOf("users"))
        assertThat(toApp().status).isEqualTo(403)
        provider.userInfo = mapOf("sub" to "id-of-mira", "app_groups" to listOf("users"), "email" to "another@example.org", "email_verified" to true)
        val mira = toApp()
        assertThat(mira.status).isEqualTo(200)
        assertThat(mira["user"].get("email").asString()).describedAs("the token has said it already").isEqualTo("mira@example.org")
        person("mira", "chess")
        assertThat(toApp().status).describedAs("the token has said it already").isEqualTo(403)
        provider.claims = provider.claims + ("app_groups" to "users")
        assertThat(toApp().status).describedAs("one group as a text").isEqualTo(200)
    }

    @Test
    fun `with only the group for administrators, the app works as before`() {
        server("--kortopia.oidc.home.admins-group=admins").use { half ->
            half.clock.now = Instant.now()
            person("mira", "admins", claim = "groups")
            assertThat(toApp(half)["code"].asString()).isEqualTo("no_user")
            assertThat(toBackoffice(half).isIn()).isTrue()
            assertThat(provider.scopes).contains("groups")
            half.createUser("mira", email = "mira@example.org", password = password, isEmailTrusted = true)
            person("mira", "chess", claim = "groups")
            val phone = toApp(half)
            assertThat(phone.status).isEqualTo(200)
            half.clock.forward(Duration.ofDays(100))
            assertThat(phone.client(half).isIn()).isTrue()
        }
    }

    @Test
    fun `without the settings nothing is asked, and nothing is different`() {
        server().use { plain ->
            plain.clock.now = Instant.now()
            person("mira", "users", "admins")
            assertThat(toApp(plain)["code"].asString()).isEqualTo("no_user")
            assertThat(provider.scopes).containsExactly("openid", "email", "profile")
            plain.createUser("mira", email = "mira@example.org", isEmailTrusted = true)
            val phone = toApp(plain)
            assertThat(phone["expiresAt"].asLong()).isEqualTo(plain.clock.millis() + Duration.ofDays(180).toMillis())
            plain.clock.forward(Duration.ofDays(100))
            assertThat(phone.client(plain).isIn()).isTrue()
        }
    }
}
