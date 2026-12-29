package dk.frankbille.kortopia.server.user.administration

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.synckey.SyncKeyService
import dk.frankbille.kortopia.server.user.UserService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture

class UserAdministrationTest {

    private val server = Server.shared

    @BeforeEach
    fun reset() = server.reset()

    private fun signIn(
        login: String,
        password: String,
    ) = server.anonymous().post("/auth/sign-in", mapOf("login" to login, "password" to password, "device" to "x"))

    @Test
    fun `makes, changes, disables and deletes users`() {
        val admin = server.admin()
        val made =
            admin.post(
                "/admin/users",
                mapOf(
                    "username" to "Åse.2",
                    "email" to "aase@example.org",
                    "password" to "seven green teapots",
                ),
            )

        assertThat(made.status).isEqualTo(201)

        val id = made["id"].asString()
        val session = Client(server, signIn("åse.2", "seven green teapots")["key"].asString())

        assertThat(admin.patch("/admin/users/$id", mapOf("disabled" to true))["disabled"].asBoolean()).isTrue()
        assertThat(session.get("/me").status).isEqualTo(401)
        assertThat(signIn("åse.2", "seven green teapots").status).isEqualTo(401)

        admin.patch("/admin/users/$id", mapOf("disabled" to false))
        assertThat(session.get("/me").status)
            .describedAs("the session is gone for good")
            .isEqualTo(401)

        assertThat(
            admin.patch("/admin/users/$id", mapOf("password" to "eight blue kettles", "email" to "")).json.has("email"),
        ).isFalse()
        assertThat(signIn("aase@example.org", "eight blue kettles").status).isEqualTo(401)
        assertThat(signIn("Åse.2", "eight blue kettles").status).isEqualTo(200)

        assertThat(
            admin.get("/admin/users")["users"].toList().map {
                it.get("username").asString()
            },
        ).containsExactly(Server.ADMIN, "Åse.2")
        assertThat(admin.delete("/admin/users/$id").status).isEqualTo(204)
        assertThat(admin.delete("/admin/users/$id").status).isEqualTo(404)
        assertThat(admin.patch("/admin/users/$id", mapOf("disabled" to true)).status).isEqualTo(404)
    }

    @Test
    fun `two users can't have the same name or email, however it is written`() {
        val admin = server.admin()
        admin.post("/admin/users", mapOf("username" to "Mira", "email" to "mira@example.org"))

        assertThat(admin.post("/admin/users", mapOf("username" to "mIRA")).status).isEqualTo(409)
        assertThat(
            admin.post("/admin/users", mapOf("username" to "other", "email" to "MIRA@example.org")).status,
        ).isEqualTo(409)

        val other = admin.post("/admin/users", mapOf("username" to "other"))["id"].asString()
        assertThat(admin.patch("/admin/users/$other", mapOf("email" to "Mira@Example.org")).status).isEqualTo(409)

        for (name in listOf("a", "mira@example.org", "with space", "x".repeat(41), "a/b", "")) {
            assertThat(
                admin.post("/admin/users", mapOf("username" to name), wrong = true).status,
            ).describedAs(name).isEqualTo(400)
        }
    }

    @Test
    fun `there is always an administrator, also when two remove each other at once`() {
        val admin = server.admin()
        val me = admin.get("/me")["id"].asString()

        assertThat(admin.patch("/admin/users/$me", mapOf("administrator" to false)).status).isEqualTo(409)
        assertThat(admin.patch("/admin/users/$me", mapOf("disabled" to true)).status).isEqualTo(409)
        assertThat(admin.delete("/admin/users/$me").status).isEqualTo(409)

        val users = server.bean<UserService>()
        repeat(5) { round ->
            server.createUser("second$round", isAdministrator = true)
            val both =
                listOf(
                    Server.ADMIN,
                    "second$round",
                ).map { server.signedIn(it) to users.findUserByLogin(it)!!.id }
            both
                .map { (client, id) ->
                    CompletableFuture.supplyAsync {
                        client.patch(
                            "/admin/users/$id",
                            mapOf("administrator" to false),
                        )
                    }
                }.forEach { it.get() }
            val left = users.findUsers().single { it.isAdministrator }
            server.signedIn(left.username).patch("/admin/users/$me", mapOf("administrator" to true))
            server.admin().delete("/admin/users/${both.last().second}")
            assertThat(users.findUsers().map { it.username }).containsExactly(Server.ADMIN)
        }
    }

    @Test
    fun `ordinary users can't do any of it`() {
        val user = server.signedIn("mira")
        for (client in listOf(user to 403, server.sync() to 403, server.anonymous() to 401)) {
            assertThat(client.first.get("/admin/users").status).isEqualTo(client.second)
            assertThat(client.first.post("/admin/users", mapOf("username" to "x1")).status).isEqualTo(client.second)
            assertThat(
                client.first.patch("/admin/users/x", mapOf("administrator" to true)).status,
            ).isEqualTo(client.second)
            assertThat(client.first.delete("/admin/users/x").status).isEqualTo(client.second)
            assertThat(client.first.get("/admin/sync-keys").status).isEqualTo(client.second)
            assertThat(client.first.post("/admin/sync-keys", mapOf("name" to "x")).status).isEqualTo(client.second)
            assertThat(client.first.post("/admin/expire-cursors").status).isEqualTo(client.second)
        }
    }

    @Test
    fun `a sync key is shown once, can only deliver, and is replaced and revoked`() {
        val admin = server.admin()
        val made = admin.post("/admin/sync-keys", mapOf("name" to "nightly"))

        assertThat(made.status).isEqualTo(201)

        val key = made["key"].asString()
        assertThat(key).startsWith("kpk_")

        val listed = admin.get("/admin/sync-keys")
        assertThat(listed["keys"].single().get("name").asString()).isEqualTo("nightly")
        assertThat(listed.text).doesNotContain(key)
        assertThat(
            server.jdbcTemplate
                .queryForList("SELECT * FROM sync_key")
                .toString(),
        ).doesNotContain(key.removePrefix("kpk_"))
        assertThat(server.bean<SyncKeyService>().authenticate(key)).isNotNull()

        val sync = Client(server, key)
        for (path in listOf("/me", "/me/sessions", "/admin/users", "/sets", "/changes/cards", "/changes/prices")) {
            assertThat(sync.get(path).status).describedAs(path).isEqualTo(403)
        }

        assertThat(sync.post("/portfolio/sync", mapOf("changes" to emptyList<Any>())).status).isEqualTo(403)
        assertThat(sync.post("/auth/renew").status).isEqualTo(403)

        assertThat(admin.delete("/admin/sync-keys/${made["id"].asString()}").status).isEqualTo(204)
        assertThat(server.bean<SyncKeyService>().authenticate(key)).isNull()
        assertThat(sync.get("/admin/users").status).isEqualTo(401)
    }
}
