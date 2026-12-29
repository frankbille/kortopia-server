package dk.frankbille.kortopia.server.backoffice.maintenance

import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.backoffice.Backoffice
import dk.frankbille.kortopia.server.fixture.card
import dk.frankbille.kortopia.server.fixture.cards
import dk.frankbille.kortopia.server.fixture.set
import dk.frankbille.kortopia.server.fixture.sets
import dk.frankbille.kortopia.server.portfolio.Phone
import dk.frankbille.kortopia.server.portfolio.add
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension

/** Sync keys, all apps that fetch again, and the list of what was done. */
@ExtendWith(OutputCaptureExtension::class)
class MaintenancePageControllerTest {

    private val server get() = Backoffice.server

    @BeforeEach
    fun reset() = Backoffice.reset()

    private val keys = "/backoffice/keys"

    @Nested
    inner class SyncKeys {

        @Test
        fun `a key is made, shown once, listed and withdrawn`() {
            val browser = Backoffice.signedIn()
            assertThat(browser.get(keys).text).contains("There are no keys")
            val form = browser.get(keys).form(keys) + ("name" to " nightly sync ")
            val made = browser.post(keys, form)
            assertThat(made.status).isEqualTo(200)
            assertThat(made.text).contains("The key for nightly sync")
            val key =
                Regex("kpk_[\\w-]{40,}")
                    .findAll(made.html)
                    .map { it.value }
                    .toList()
                    .single()

            // The browser's button to load the page again sends the same once more.
            val again = browser.post(keys, form)
            assertThat(again.status).isEqualTo(409)
            assertThat(again.html).doesNotContain("kpk_")
            val list = browser.get(keys)
            assertThat(list.rows.drop(1))
                .containsExactly(listOf("nightly sync", "15 June 2030", "Never", "Withdraw…"))
            Client(server, key).sets(set("en/moss1"))
            assertThat(browser.get(keys).rows[1][2]).isEqualTo("just now")

            val id = server.jdbcTemplate.queryForObject("SELECT id FROM sync_key", String::class.java)!!
            val ask = browser.get("$keys/$id/withdraw")
            assertThat(ask.text).contains("Withdraw the key “nightly sync”?").contains("This can't be undone")
            assertThat(browser.submit(ask, "$keys/$id/withdraw").location).isEqualTo("$keys?done=withdrawn")
            assertThat(browser.submit(ask, "$keys/$id/withdraw").status).isEqualTo(404)
            assertThat(browser.get(keys).text).contains("There are no keys")
            for (page in listOf(
                keys,
                "/backoffice/deliveries",
                "/backoffice/maintenance",
            )) {
                assertThat(browser.get(page).html).doesNotContain(key)
            }
        }

        @Test
        fun `a key needs a name that can be read`() {
            val browser = Backoffice.signedIn()
            for (name in listOf("", "  ", "x".repeat(101), "a\u0000b", "a\nb")) {
                assertThat(
                    browser.submit(browser.get(keys), keys, "name" to name).status,
                ).describedAs(name).isEqualTo(400)
            }
            assertThat(
                browser.post(keys, browser.get(keys).form(keys) + mapOf("name" to "nightly", "next" to "1")).status,
            ).isEqualTo(400)
            assertThat(server.jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sync_key", Int::class.java)).isZero()
            val made = browser.submit(browser.get(keys), keys, "name" to "<b>nightly</b> & son")
            assertThat(made.html).contains("&lt;b&gt;nightly").doesNotContain("<b>nightly")
        }
    }

    @Nested
    inner class FetchingAgain {

        @Test
        fun `every app fetches everything again, and keeps its cards`() {
            val sync = server.sync()
            sync.sets(set("en/moss1"))
            sync.cards(card("en/moss1-1"))
            val theo = server.signedIn("theo")
            val phone = Phone(theo).also { it.sync(add()) }
            val cursor = theo.get("/changes/cards")["cursor"].asString()
            val browser = Backoffice.signedIn()
            val ask = browser.get("/backoffice/maintenance/fetch-again")
            assertThat(ask.text).contains("Nobody is signed out, and nothing is deleted")
            assertThat(theo.get("/changes/cards?cursor=$cursor").status).isEqualTo(200)
            assertThat(
                browser.submit(ask, "/backoffice/maintenance/fetch-again").location,
            ).isEqualTo("/backoffice/maintenance?done=fetch-again")
            assertThat(theo.get("/changes/cards?cursor=$cursor").status).isEqualTo(410)
            assertThat(phone.send().status).isEqualTo(410)
            assertThat(phone.fresh()).hasSize(1)
        }
    }

    @Nested
    inner class WhatWasDone {

        @Test
        fun `what administrators did is listed, here and through the API, without anything secret`(
            output: CapturedOutput,
        ) {
            val admin = server.admin()
            val made =
                admin
                    .post(
                        "/admin/users",
                        mapOf(
                            "username" to "theo",
                            "email" to "theo@example.org",
                            "password" to "seven green teapots",
                        ),
                    )["id"]
                    .asString()
            admin.patch(
                "/admin/users/$made",
                mapOf(
                    "password" to "eight blue kettles",
                    "email" to "other@example.org",
                    "administrator" to true,
                ),
            )
            val apiKey = admin.post("/admin/sync-keys", mapOf("name" to "for theo@example.org"))["key"].asString()
            // What changes nothing isn't something that was done.
            admin.patch("/admin/users/$made", mapOf("administrator" to true, "disabled" to false))
            val session = server.signedIn("theo", "iPhone").key!!

            Backoffice.person("person-1", "mira@example.org", "admins")
            val browser = Backoffice.signedIn()
            val cookie = browser.cookies.getValue("kortopia-backoffice")
            val page = { browser.get("/backoffice/users/$made") }
            for (action in listOf(
                "sign-out",
                "turn-off",
                "turn-on",
            )) {
                browser.submit(page(), "/backoffice/users/$made/$action")
            }
            val key =
                Regex(
                    "kpk_[\\w-]+",
                ).find(browser.submit(browser.get(keys), keys, "name" to "nightly").html)!!.value
            browser.submit(
                browser.get("/backoffice/users/$made/delete"),
                "/backoffice/users/$made/delete",
                "name" to "theo",
            )
            browser.submit(
                browser.get("/backoffice/users/$made/delete").takeIf { it.status == 200 }
                    ?: browser.get("/backoffice/maintenance/fetch-again"),
                "/backoffice/maintenance/fetch-again",
            )

            val list = browser.get("/backoffice/maintenance")
            val at = "15 June 2030, 14:00"
            assertThat(list.rows.drop(1)).containsExactly(
                listOf(at, "mira here", "Made all apps fetch everything again"),
                listOf(at, "mira here", "Deleted the user, with their portfolio theo"),
                listOf(at, "mira here", "Made the sync key nightly"),
                listOf(at, "mira here", "Turned on the user theo"),
                listOf(at, "mira here", "Turned off the user theo"),
                listOf(at, "mira here", "Signed out the user everywhere theo"),
                listOf(at, "keeper through the API", "Made the sync key for (an email)"),
                listOf(at, "keeper through the API", "Changed the email of the user theo"),
                listOf(at, "keeper through the API", "Gave the user a new password theo"),
                listOf(at, "keeper through the API", "Made the user an administrator theo"),
                listOf(at, "keeper through the API", "Made the user theo"),
            )
            val stored =
                server.jdbcTemplate
                    .queryForList("SELECT * FROM administrator_action")
                    .toString()
            for (secret in listOf("example.org", "teapots", "kettles", apiKey, key, session, admin.key!!, cookie)) {
                assertThat(list.html.substringAfter("<main")).doesNotContain(secret)
                assertThat(stored).doesNotContain(secret)
                assertThat(output.all).doesNotContain(secret)
            }
        }

        @Test
        fun `what fails isn't in the list`() {
            val browser = Backoffice.signedIn()
            val keeper = server.jdbcTemplate.queryForObject("SELECT id FROM app_user", String::class.java)!!
            assertThat(
                browser
                    .post(
                        "/backoffice/users/$keeper/turn-off",
                        browser.get("/backoffice").form("/backoffice/sign-out"),
                    ).status,
            ).isEqualTo(409)
            assertThat(browser.get("/backoffice/maintenance").text).contains("Nothing yet")
        }
    }
}
