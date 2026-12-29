package dk.frankbille.kortopia.server.backoffice.user

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.backoffice.Browser
import dk.frankbille.kortopia.server.backoffice.Page
import dk.frankbille.kortopia.server.exceptions.ErrorCodeException
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import dk.frankbille.kortopia.server.key.Keys
import dk.frankbille.kortopia.server.maintenance.MaintenanceService
import dk.frankbille.kortopia.server.portfolio.Phone
import dk.frankbille.kortopia.server.portfolio.add
import dk.frankbille.kortopia.server.session.BackofficeAdministrator
import dk.frankbille.kortopia.server.session.BackofficeSessionService
import dk.frankbille.kortopia.server.synckey.CreateSyncKeyInput
import dk.frankbille.kortopia.server.synckey.SyncKeyService
import dk.frankbille.kortopia.server.user.UserService
import dk.frankbille.kortopia.server.user.administration.ChangeUserInput
import dk.frankbille.kortopia.server.user.administration.CreateUserInput
import dk.frankbille.kortopia.server.user.administration.UserAdministrationService
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.CompletableFuture

/**
 * Tries to look after users, keys and deliveries without being let in to, and to do as an administrator what not even
 * they can.
 */
class WhoAdministratesTest {

    private val server get() = Backoffice.server
    private lateinit var theo: String
    private lateinit var phone: Client
    private lateinit var session: String
    private lateinit var key: String
    private lateinit var delivery: String

    @BeforeEach
    fun reset() {
        Backoffice.reset()
        val sync = server.sync()
        sync.sets(set("en/moss1"))
        sync.cards(card("en/moss1-001"))
        phone = server.signedIn("theo")
        Phone(phone).sync(add())
        theo = phone.get("/me")["id"].asString()
        session = one("SELECT id FROM session WHERE user_id = '$theo'")
        key = one("SELECT id FROM sync_key")
        delivery = one("SELECT id FROM delivery WHERE kind = 'cards'")
        server.settled()
    }

    private fun one(sql: String) = server.jdbcTemplate.queryForObject(sql, String::class.java)!!

    private val pages get() =
        listOf(
            "/backoffice/users",
            "/backoffice/users/$theo",
            "/backoffice/users/$theo/delete",
            "/backoffice/keys",
            "/backoffice/keys/$key/withdraw",
            "/backoffice/deliveries",
            "/backoffice/deliveries/$delivery",
            "/backoffice/maintenance",
            "/backoffice/maintenance/fetch-again",
        )

    /** Everything that can be sent, with what would make it work. */
    private val actions get() =
        listOf(
            "/backoffice/users/$theo/turn-off" to emptyMap(),
            "/backoffice/users/$theo/turn-on" to emptyMap(),
            "/backoffice/users/$theo/sign-out" to emptyMap(),
            "/backoffice/users/$theo/sign-out-device" to mapOf("session" to session),
            "/backoffice/users/$theo/delete" to mapOf("name" to "theo"),
            "/backoffice/keys" to mapOf("name" to "stolen", "next" to "00000000-0000-4000-8000-000000000001"),
            "/backoffice/keys/$key/withdraw" to emptyMap(),
            "/backoffice/maintenance/fetch-again" to emptyMap<String, String>(),
        )

    /** Everything any of it could change. When somebody was last active is left out, as it changes by looking. */
    private fun everything() =
        listOf(
            "app_user",
            "session",
            "identity",
            "sync_key",
            "portfolio_copy",
            "delivery",
            "administrator_action",
            "server_state",
        ).associateWith { table ->
            server.jdbcTemplate
                .queryForList("SELECT * FROM $table")
                .map { (it - "last_used_at").toString() }
                .sorted()
        }

    private fun assertOut(
        page: Page,
        address: String,
    ) {
        assertThat(page.status).describedAs(address).isIn(303, 403)
        if (page.status ==
            303
        ) {
            assertThat(page.location).startsWith("/backoffice/sign-in")
        } else {
            assertThat(page.text).contains("Nothing was changed")
        }
        assertThat(page.html).doesNotContain("theo").doesNotContain("kpk_")
    }

    private fun tie(
        user: String,
        subject: String,
    ) = server.jdbcTemplate.update(
        "INSERT INTO identity (id, user_id, issuer, subject, provider, created_at) VALUES (?, ?, ?, ?, 'home', 0)",
        "i-$subject",
        user,
        Backoffice.issuer,
        subject,
    )

    private fun assertRefusesThemselves(id: String) {
        val browser = Backoffice.signedIn()
        val page = browser.get("/backoffice/users/$id")
        assertThat(page.text).contains("This is you")
        assertThat(page.html).doesNotContain("/$id/turn-off").doesNotContain("/$id/delete")
        assertThat(
            browser.get("/backoffice/users/$id/delete").text,
        ).contains("can't be deleted. This is you").doesNotContain("Delete for good")
        val name = server.bean<UserService>().findUser(id)!!.username
        for (action in listOf("turn-off", "delete")) {
            val answer =
                browser.post(
                    "/backoffice/users/$id/$action",
                    page.form("/backoffice/users/$id/sign-out") + ("name" to name),
                )
            assertThat(answer.status).describedAs(action).isEqualTo(409)
            assertThat(answer.text).contains("yourself")
        }
        assertThat(server.bean<UserService>().findUser(id)!!.isDisabled).isFalse()
        // They can sign themselves out elsewhere, and stay here.
        assertThat(browser.submit(page, "/backoffice/users/$id/sign-out").status).isEqualTo(303)
        assertThat(browser.get("/backoffice").status).isEqualTo(200)
    }

    @Nested
    inner class NotLetIn {

        @Test
        fun `nobody but an administrator sees a page or changes anything`() {
            val over = Backoffice.signedIn()
            val token = over.get("/backoffice").form("/backoffice/sign-out")
            val cookie = over.cookies.getValue("kortopia-backoffice")
            server.bean<BackofficeSessionService>().endSessionsOfPerson(Backoffice.issuer, "person-1")
            val before = everything()
            val keys = listOf(phone.key!!, Keys.create(Keys.BACKOFFICE_PREFIX), "", cookie)
            val browsers =
                listOf(Browser(server)) +
                    keys.map { key -> Browser(server).also { it.cookies["kortopia-backoffice"] = key } }
            for (address in pages) {
                for (browser in browsers) assertOut(browser.get(address), address)
                for (key in keys) assertOut(Browser(server).get(address, "Authorization" to "Bearer $key"), address)
            }
            for ((address, fields) in actions) {
                for (browser in browsers) {
                    val kept = browser.cookies.toMap()
                    assertOut(browser.post(address, fields), address)
                    browser.cookies += kept
                    assertOut(browser.post(address, fields + token), address)
                    browser.cookies += kept
                }
                for (key in keys) {
                    assertOut(
                        Browser(server).post(address, fields + token, "Authorization" to "Bearer $key"),
                        address,
                    )
                }
            }
            assertThat(everything()).isEqualTo(before)
        }

        @Test
        fun `the API's administrator and a sync key have no way in here either`() {
            val keys = listOf(server.admin().key!!, server.sync().key!!)
            val before = everything()
            for (key in keys) {
                val browser = { Browser(server).also { it.cookies["kortopia-backoffice"] = key } }
                for (address in pages) assertOut(browser().get(address, "Authorization" to "Bearer $key"), address)
                for ((address, fields) in actions) {
                    assertOut(
                        browser().post(
                            address,
                            fields,
                            "Authorization" to "Bearer $key",
                        ),
                        address,
                    )
                }
            }
            assertThat(everything()).isEqualTo(before)
        }

        @Test
        fun `a session that has run out can't finish what it began`() {
            val browser = Backoffice.signedIn()
            val page = browser.get("/backoffice/users/$theo/delete")
            server.clock.forward(Duration.ofHours(8))
            val before = everything()
            assertOut(browser.submit(page, "/backoffice/users/$theo/delete", "name" to "theo"), "delete")
            assertThat(everything()).isEqualTo(before)
        }

        @Test
        fun `another site can't make an administrator's browser do it, and a link does nothing`() {
            val browser = Backoffice.signedIn()
            val other = Backoffice.signedIn().let { it.get("/backoffice").form("/backoffice/sign-out") }
            val before = everything()
            for ((address, fields) in actions) {
                for (token in listOf(emptyMap(), mapOf("_csrf" to ""), mapOf("_csrf" to Keys.create()), other)) {
                    assertThat(browser.post(address, fields + token).status).describedAs(address).isEqualTo(403)
                }
                val query =
                    (fields + browser.get("/backoffice").form("/backoffice/sign-out")).entries.joinToString("&") {
                        "${it.key}=${it.value}"
                    }
                assertThat(browser.get("$address?$query").status).describedAs(address).isIn(200, 404, 405)
            }
            for (page in pages) assertThat(browser.get(page).status).describedAs(page).isEqualTo(200)
            assertThat(everything()).isEqualTo(before)
        }

        @Test
        fun `a withdrawn key no longer delivers, and a delivered one opens nothing else`() {
            val browser = Backoffice.signedIn()
            val made = browser.submit(browser.get("/backoffice/keys"), "/backoffice/keys", "name" to "nightly")
            val key = Regex("kpk_[\\w-]+").find(made.html)!!.value
            val program = Client(server, key)
            program.cards(card("en/moss1-002"))
            assertThat(program.get("/admin/users").status).isEqualTo(403)
            assertThat(program.get("/me").status).isEqualTo(403)
            val id =
                server
                    .bean<SyncKeyService>()
                    .findSyncKeys()
                    .single { it.name == "nightly" }
                    .id
            assertThat(
                browser.submit(browser.get("/backoffice/keys/$id/withdraw"), "/backoffice/keys/$id/withdraw").location,
            ).isEqualTo("/backoffice/keys?done=withdrawn")
            assertThat(program.deliver("/ingest/cards", listOf(card("en/moss1-003"))).status).isEqualTo(401)
            assertThat(browser.get("/backoffice/deliveries").text).contains("by nightly")
        }
    }

    @Nested
    inner class WhatNotEvenTheyCan {

        @Test
        fun `an administrator can't turn off or delete themselves, whichever way they came`() {
            val users = server.bean<UserService>()
            // The provider says that the person is mira. First nobody here is tied to them, then a user with another
            // name.
            val namesake = server.createUser("Mira").id
            assertRefusesThemselves(namesake)
            val tied = server.createUser("somebody").id
            tie(tied, "person-1")
            assertRefusesThemselves(tied)

            // Then the namesake is another person, and isn't kept.
            val browser = Backoffice.signedIn()
            assertThat(
                browser
                    .submit(
                        browser.get("/backoffice/users/$namesake"),
                        "/backoffice/users/$namesake/turn-off",
                    ).status,
            ).isEqualTo(303)
            assertThat(users.findUser(namesake)!!.isDisabled).isTrue()

            // With the key of an administrator who uses the API.
            val admin = server.admin()
            server.createUser("second", password = "seven green teapots", isAdministrator = true)
            val own = admin.get("/me")["id"].asString()
            for (answer in listOf(
                admin.patch("/admin/users/$own", mapOf("disabled" to true)),
                admin.delete("/admin/users/$own"),
            )) {
                assertThat(answer.status).isEqualTo(409)
                assertThat(answer["code"].asString()).isEqualTo("yourself")
            }
            assertThat(admin.get("/me").status).isEqualTo(200)
        }

        @Test
        fun `a namesake who is somebody else at the provider can be turned off`() {
            val other = server.createUser("mira").id
            tie(other, "person-2")
            val browser = Backoffice.signedIn()
            assertThat(
                browser.submit(browser.get("/backoffice/users/$other"), "/backoffice/users/$other/turn-off").status,
            ).isEqualTo(303)
            assertThat(server.bean<UserService>().findUser(other)!!.isDisabled).isTrue()
        }

        @Test
        fun `the last way in is kept`() {
            val users = server.bean<UserService>()
            val keeper = users.findUserByLogin(Server.ADMIN)!!.id
            val browser = Backoffice.signedIn()

            fun turnOff() =
                browser.post(
                    "/backoffice/users/$keeper/turn-off",
                    browser.get("/backoffice").form("/backoffice/sign-out"),
                )
            assertThat(
                browser.get("/backoffice/users/$keeper").text,
            ).contains("can't be turned off or deleted. The server needs an administrator.")
            assertThat(turnOff().status).isEqualTo(409)

            // Another, but without a password: when the provider is away, they can't get in.
            val second = server.createUser("second", isAdministrator = true).id
            assertThat(browser.get("/backoffice/users/$keeper").text).contains("an administrator with a password")
            assertThat(turnOff().status).isEqualTo(409)
            assertThat(
                browser
                    .post(
                        "/backoffice/users/$keeper/delete",
                        browser.get("/backoffice").form("/backoffice/sign-out") + ("name" to Server.ADMIN),
                    ).status,
            ).isEqualTo(409)
            assertThat(
                server.admin().patch("/admin/users/$keeper", mapOf("administrator" to false))["code"].asString(),
            ).isEqualTo("last_administrator")
            assertThat(users.findUser(keeper)!!.isDisabled).isFalse()

            server.changeUser(second, ChangeUserInput(password = "seven green teapots"))
            assertThat(turnOff().status).isEqualTo(303)
            assertThat(users.findUser(keeper)!!.isDisabled).isTrue()
        }

        /**
         * The API's administrator can make the server forget who somebody is at the provider. It is the same person all
         * the same.
         */
        @Test
        fun `undoing who somebody is at the provider is no way around it`() {
            val users = server.bean<UserService>()
            val own = server.createUser("somebody", password = "seven green teapots", isAdministrator = true).id
            tie(own, "person-1")
            val before = Backoffice.signedIn()
            assertThat(server.signedIn("somebody").delete("/admin/users/$own/identities").status).isEqualTo(204)
            assertThat(before.get("/backoffice").status).describedAs("signs in again").isEqualTo(303)
            assertRefusesThemselves(own)

            // Turned off afterwards by another, they don't get in, and can't turn themselves on.
            val open = Backoffice.signedIn()
            assertThat(server.admin().patch("/admin/users/$own", mapOf("disabled" to true)).status).isEqualTo(200)
            assertThat(open.get("/backoffice").status).isEqualTo(303)
            val again = Backoffice.signedIn()
            for (address in pages) assertOut(again.get(address), address)

            // As another user they are let in, and what was theirs is still not theirs to delete.
            tie(server.createUser("another").id, "person-1")
            val browser = Backoffice.signedIn()
            assertThat(browser.get("/backoffice/users/$own").text).contains("This is you")
        }

        @Test
        fun `somebody whose name at the provider is an email is known as themselves`() {
            Backoffice.person("person-1", "mira@example.org", "admins")
            assertRefusesThemselves(server.createUser("mira").id)
            assertThat(one("SELECT name FROM backoffice_administrator")).isEqualTo("mira")
        }
    }

    @Nested
    inner class AtTheSameTime {

        /** The rules let them in before they were turned off, and what they sent waited for that to be done. */
        @Test
        fun `somebody who was just turned off can't finish what they began`() {
            val administration = server.bean<UserAdministrationService>()
            val syncKeyService = server.bean<SyncKeyService>()
            Backoffice.signedIn()
            val row = server.jdbcTemplate.queryForMap("SELECT id, name, issuer, subject FROM backoffice_session")
            val me =
                BackofficeAdministrator(
                    row["id"] as String,
                    row["name"] as String,
                    row["issuer"] as String,
                    row["subject"] as String,
                )
            val user = server.createUser("somebody").id
            tie(user, "person-1")
            server.changeUser(user, ChangeUserInput(disabled = true))
            val before = everything()
            val tries =
                listOf<() -> Unit>(
                    {
                        administration.deleteUser(me, theo)
                    },
                    {
                        administration.changeUser(me, theo, ChangeUserInput(disabled = true))
                    },
                    { administration.changeUser(me, user, ChangeUserInput(disabled = false)) },
                    {
                        syncKeyService.createSyncKey(me, CreateSyncKeyInput("stolen"))
                    },
                    { syncKeyService.withdrawSyncKey(me, key) },
                    { server.bean<MaintenanceService>().expireCursors(me) },
                    {
                        administration.signOutEverywhere(me, theo)
                    },
                    { administration.signOut(me, theo, session) },
                    { administration.forgetIdentities(me, theo) },
                    { administration.createUser(me, CreateUserInput("stolen", null, null, administrator = true)) },
                )
            for (attempt in tries) {
                assertThat(
                    catchThrowableOfType(ErrorCodeException::class.java) {
                        attempt()
                    }.errorCode.code,
                ).isEqualTo("not_signed_in")
            }
            assertThat(everything()).isEqualTo(before)
        }

        @Test
        fun `signing in while turned off gives nothing, also when turned on later`() {
            val users = server.bean<UserService>()
            val user = server.createUser("somebody").id
            tie(user, "person-1")
            server.changeUser(user, ChangeUserInput(disabled = true))
            val browser = Backoffice.signedIn()
            val key = browser.cookies.getValue("kortopia-backoffice")
            assertThat(browser.get("/backoffice").status).isEqualTo(303)
            server.changeUser(user, ChangeUserInput(disabled = false))
            browser.cookies["kortopia-backoffice"] = key
            assertThat(browser.get("/backoffice").status).isEqualTo(303)
        }

        @Test
        fun `users are made and changed at the same time without waiting for each other in a circle`() {
            val admin = server.admin()
            val answers =
                (1..60)
                    .map { n ->
                        CompletableFuture.supplyAsync {
                            if (n % 2 ==
                                0
                            ) {
                                admin
                                    .post(
                                        "/admin/users",
                                        mapOf("username" to "user$n", "email" to "e${n / 6}@example.org"),
                                    ).status
                            } else {
                                admin.patch("/admin/users/$theo", mapOf("email" to "e${n / 6}@example.org")).status
                            }
                        }
                    }.map { it.get() }
            assertThat(answers).allMatch { it in listOf(200, 201, 409) }
        }
    }
}
