package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.http.HtmlForm
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.provider.BackofficeSignIn
import dk.frankbille.kortopia.contract.provider.PretendPerson
import dk.frankbille.kortopia.contract.provider.PretendProvider
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.PhoneChanges
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** What an administrator can change in the backoffice. Each form needs the token of the page it is on. */
class BackofficeFormsTest {

    private val provider = PretendProvider()
    private val server = TestServer(settings = provider.settings() + BackofficeSignIn.settings)
    private val keptPages = KeptAnswers(onEveryAnswer = KeptAnswers.ON_EVERY_PAGE)
    private lateinit var browser: Client

    @BeforeAll
    fun signIn() {
        browser = signInAs("forms")
        // The epoch is made when it is first needed.
        server.administrator().get("/changes/cards").expect(200)
    }

    @AfterAll
    fun stop() {
        server.close()
        provider.close()
    }

    @Nested
    inner class SyncKeys {

        @Test
        fun `a key is made`() {
            val form = formOn("/backoffice/keys", "/backoffice/keys").with("name", "Made in the backoffice")

            refusedWithoutToken(form)
            assertThat(keys("Made in the backoffice")).isZero()
            val answer = form.send(browser).expect(200)

            assertThat(keys("Made in the backoffice")).isOne()
            assertThat(answer.text).containsPattern("kpk_[\\w-]{43}")
        }

        @Test
        fun `a key is withdrawn`() {
            server.newDeliverer("To be withdrawn")
            val id = server.database.value("SELECT id FROM sync_key WHERE name = 'To be withdrawn'")
            val address = "/backoffice/keys/$id/withdraw"
            val form = formOn(address, address)

            refusedWithoutToken(form)
            assertThat(keys("To be withdrawn")).isOne()
            val answer = form.send(browser)

            assertThat(keys("To be withdrawn")).isZero()
            assertThat(answer.expect(303).header("Location")).isEqualTo("/backoffice/keys?done=withdrawn")
        }
    }

    @Nested
    inner class Users {

        @Test
        fun `a user is turned off and on`() {
            server.newUser("aksel")
            val id = userId("aksel")
            val turnOff = formOn("/backoffice/users/$id", "/backoffice/users/$id/turn-off")

            refusedWithoutToken(turnOff)
            assertThat(isDisabled("aksel")).isFalse()
            val turnedOff = turnOff.send(browser)
            assertThat(isDisabled("aksel")).isTrue()

            val turnOn = formOn("/backoffice/users/$id", "/backoffice/users/$id/turn-on")
            refusedWithoutToken(turnOn)
            assertThat(isDisabled("aksel")).isTrue()
            val turnedOn = turnOn.send(browser)

            assertThat(isDisabled("aksel")).isFalse()
            assertThat(turnedOff.header("Location")).isEqualTo("/backoffice/users/$id?done=turned-off")
            assertThat(turnedOn.header("Location")).isEqualTo("/backoffice/users/$id?done=turned-on")
        }

        @Test
        fun `a user is signed out everywhere`() {
            val phone = server.newUser("bodil")
            val id = userId("bodil")
            val form = formOn("/backoffice/users/$id", "/backoffice/users/$id/sign-out")

            refusedWithoutToken(form)
            phone.get("/me").expect(200)
            val answer = form.send(browser)

            phone.get("/me").expect(401)
            assertThat(answer.expect(303).header("Location")).isEqualTo("/backoffice/users/$id?done=signed-out")
        }

        @Test
        fun `a user is signed out on one device`() {
            val phone = server.newUser("carl")
            val id = userId("carl")
            val form = formOn("/backoffice/users/$id", "/backoffice/users/$id/sign-out-device")

            refusedWithoutToken(form)
            phone.get("/me").expect(200)
            val answer = form.send(browser)

            phone.get("/me").expect(401)
            assertThat(answer.expect(303).header("Location"))
                .isEqualTo("/backoffice/users/$id?done=device-signed-out")
        }

        @Test
        fun `a user is deleted when their name is written`() {
            server.newUser("dora")
            val id = userId("dora")
            val address = "/backoffice/users/$id/delete"
            val form = formOn(address, address)

            refusedWithoutToken(form.with("name", "dora"))
            form.with("name", "somebody else").send(browser).expect(400)
            assertThat(users("dora")).isOne()
            val answer = form.with("name", "dora").send(browser)

            assertThat(users("dora")).isZero()
            assertThat(answer.expect(303).header("Location")).isEqualTo("/backoffice/users?done=deleted")
        }

        @Test
        fun `a portfolio is moved when the name is written`() {
            val phone = server.newUser("emil")
            PhoneChanges.sync(phone, PhoneChanges.add(change = 1, copy = 1)).expect(200)
            server.newUser("frida")
            val from = userId("emil")
            val to = userId("frida")
            val form = formOn("/backoffice/users/$from/move?to=$to", "/backoffice/users/$from/move")

            refusedWithoutToken(form.with("name", "frida"))
            form.with("name", "somebody else").send(browser).expect(400)
            assertThat(copies("emil")).isOne()
            val answer = form.with("name", "frida").send(browser)

            assertThat(copies("emil")).isZero()
            assertThat(copies("frida")).isOne()
            assertThat(answer.expect(303).header("Location"))
                .isEqualTo("/backoffice/users/$to?done=portfolio-moved")
        }
    }

    @Nested
    inner class Maintenance {

        @Test
        fun `all apps are made to fetch everything again`() {
            val before = epoch()
            val address = "/backoffice/maintenance/fetch-again"
            val form = formOn(address, address)

            refusedWithoutToken(form)
            assertThat(epoch()).isEqualTo(before)
            val answer = form.send(browser)

            assertThat(epoch()).isNotEqualTo(before)
            assertThat(answer.expect(303).header("Location"))
                .isEqualTo("/backoffice/maintenance?done=fetch-again")
        }

        @Test
        fun `the token of another session is no good`() {
            val address = "/backoffice/maintenance/fetch-again"
            val form = formOn(address, address)
            val before = epoch()

            val answer = form.send(signInAs("another-session"))

            answer.expect(403)
            assertThat(epoch()).isEqualTo(before)
        }
    }

    private fun signInAs(subject: String): Client =
        BackofficeSignIn.signIn(
            server.anonymous(),
            provider,
            PretendPerson(subject, "ida", "ida@example.org", groups = listOf("moss-keepers")),
        )

    private fun formOn(
        page: String,
        action: String,
    ): HtmlForm =
        HtmlForm.on(browser.getAt(page), action)

    private fun refusedWithoutToken(form: HtmlForm) {
        val answer: Answer = form.withoutToken().send(browser)

        keptPages.compareHeaders("backoffice/form-without-token", withoutTheAddress(answer))
    }

    /** Every form is refused alike, so the kept file says nothing about which address it was sent to. */
    private fun withoutTheAddress(answer: Answer): Answer =
        Answer("POST a form without its token", answer.status, answer.headers, answer.body)

    private fun userId(username: String): String =
        server.database.value("SELECT id FROM app_user WHERE username = ?", username) as String

    private fun users(username: String): Int =
        server.database.value("SELECT COUNT(*)::int FROM app_user WHERE username = ?", username) as Int

    private fun copies(username: String): Int =
        server.database.value(
            "SELECT COUNT(*)::int FROM portfolio_copy JOIN app_user ON app_user.id = user_id " +
                "WHERE username = ? AND removed_at IS NULL",
            username,
        ) as Int

    private fun isDisabled(username: String): Boolean =
        server.database.value("SELECT disabled FROM app_user WHERE username = ?", username) as Boolean

    private fun keys(name: String): Int =
        server.database.value("SELECT COUNT(*)::int FROM sync_key WHERE name = ?", name) as Int

    private fun epoch(): Any? =
        server.database.value("SELECT epoch FROM server_state")
}
