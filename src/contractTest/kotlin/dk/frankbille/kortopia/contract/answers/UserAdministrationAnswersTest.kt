package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** What an administrator can do with users. */
class UserAdministrationAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()

    @AfterAll
    fun stop() {
        server.close()
    }

    @Nested
    inner class Making {

        @Test
        fun `a user with everything`() {
            val answer = make(
                mapOf(
                    "username" to "Ulrikke",
                    "email" to "Ulrikke@example.org",
                    "password" to TestServer.PASSWORD,
                    "administrator" to true,
                ),
            )

            kept.compare("administration/user-made", answer)
        }

        @Test
        fun `a user with only a name`() {
            kept.compare("administration/user-made-with-little", make(mapOf("username" to "vera")))
        }

        @Test
        fun `the name is checked`() {
            kept.compare("administration/user-bad-name", make(mapOf("username" to "v")))
        }

        @Test
        fun `the email is checked`() {
            val answer = make(mapOf("username" to "wanda", "email" to "wanda"))

            kept.compare("administration/user-bad-email", answer)
        }

        @Test
        fun `the password is checked`() {
            val answer = make(mapOf("username" to "wanda", "password" to "short"))

            kept.compare("administration/user-bad-password", answer)
        }

        @Test
        fun `a field that is not in the contract is refused`() {
            val answer = make(mapOf("username" to "wanda", "disabled" to true))

            kept.compare("administration/user-unknown-field", answer)
        }

        @Test
        fun `a name can only be used once`() {
            make(mapOf("username" to "xenia")).expect(201)

            kept.compare("administration/user-taken", make(mapOf("username" to "XENIA")))
        }
    }

    @Nested
    inner class Changing {

        @Test
        fun `the email`() {
            val id = newId("ane")

            val answer = change(id, mapOf("email" to "Ane@example.org"))

            kept.compare("administration/changed-email", answer)
        }

        @Test
        fun `an empty email removes it`() {
            val id = newId("birk")
            change(id, mapOf("email" to "birk@example.org")).expect(200)

            kept.compare("administration/changed-email-removed", change(id, mapOf("email" to "")))
        }

        @Test
        fun `a new password ends the sessions`() {
            val phone = server.newUser("cleo")
            val id = phone.get("/me").text("id")

            val answer = change(id, mapOf("password" to "pebbles under the old ferns"))

            kept.compare("administration/changed-password", answer)
            phone.get("/me").expect(401)
            server.anonymous().signIn("cleo", "pebbles under the old ferns", "Phone")
        }

        @Test
        fun `making them an administrator`() {
            val id = newId("dina")

            val answer = change(id, mapOf("administrator" to true))

            kept.compare("administration/changed-to-administrator", answer)
        }

        @Test
        fun `an administrator made an ordinary user loses their rights at once`() {
            val phone = server.newUser("ebba", administrator = true)
            val id = phone.get("/me").text("id")
            phone.get("/admin/users").expect(200)

            val answer = change(id, mapOf("administrator" to false))

            kept.compare("administration/changed-to-user", answer)
            kept.compare("administration/not-allowed", phone.get("/admin/users"))
        }

        @Test
        fun `disabling ends the sessions`() {
            val phone = server.newUser("fie")
            val id = phone.get("/me").text("id")

            val answer = change(id, mapOf("disabled" to true))

            kept.compare("administration/changed-to-disabled", answer)
            phone.get("/me").expect(401)
            change(id, mapOf("disabled" to false)).expect(200)
            phone.get("/me").expect(401)
        }

        @Test
        fun `several things at once`() {
            val id = newId("gro")

            val answer = change(
                id,
                mapOf("email" to "gro@example.org", "administrator" to true, "disabled" to true),
            )

            kept.compare("administration/changed-several", answer)
        }
    }

    @Nested
    inner class ChangesThatAreRefused {

        @Test
        fun `a bad email`() {
            val answer = change(newId("helle"), mapOf("email" to "helle"))

            kept.compare("administration/change-bad-email", answer)
        }

        @Test
        fun `a bad password`() {
            val answer = change(newId("iben"), mapOf("password" to "short"))

            kept.compare("administration/change-bad-password", answer)
        }

        @Test
        fun `a field that is not in the contract`() {
            val answer = change(newId("juno"), mapOf("username" to "juno2"))

            kept.compare("administration/change-unknown-field", answer)
        }

        @Test
        fun `a user that does not exist`() {
            val answer = change("00000000-0000-1000-8000-000000000001", mapOf("disabled" to true))

            kept.compare("administration/change-not-found", answer)
        }

        @Test
        fun `an email that another has`() {
            change(newId("kaja"), mapOf("email" to "kaja@example.org")).expect(200)

            val answer = change(newId("liv"), mapOf("email" to "KAJA@example.org"))

            kept.compare("administration/change-taken", answer)
        }

        @Test
        fun `disabling yourself`() {
            val phone = server.newUser("mai", administrator = true)

            val answer = phone.patch("/admin/users/${phone.get("/me").text("id")}", mapOf("disabled" to true))

            kept.compare("administration/change-yourself", answer)
        }
    }

    @Nested
    inner class Deleting {

        @Test
        fun `a user is gone`() {
            val phone = server.newUser("nete")
            val id = phone.get("/me").text("id")

            val answer = server.administrator().delete("/admin/users/$id")

            kept.compare("administration/user-deleted", answer)
            phone.get("/me").expect(401)
        }

        @Test
        fun `a user that does not exist`() {
            val answer = server.administrator().delete("/admin/users/00000000-0000-1000-8000-000000000001")

            kept.compare("administration/delete-not-found", answer)
        }

        @Test
        fun `yourself`() {
            val phone = server.newUser("olga", administrator = true)

            val answer = phone.delete("/admin/users/${phone.get("/me").text("id")}")

            kept.compare("administration/delete-yourself", answer)
        }
    }

    @Nested
    inner class ForgettingProviders {

        @Test
        fun `the providers and sessions are gone`() {
            val phone = server.newUser("pil")
            val id = phone.get("/me").text("id")
            addIdentity(id, "pil")

            val answer = server.administrator().delete("/admin/users/$id/identities")

            kept.compare("administration/providers-forgotten", answer)
            phone.get("/me").expect(401)
        }

        @Test
        fun `a user that does not exist`() {
            val answer = server.administrator()
                .delete("/admin/users/00000000-0000-1000-8000-000000000001/identities")

            kept.compare("administration/forget-not-found", answer)
        }

        @Test
        fun `an administrator without a password would have no way in`() {
            val id = newId("rosa")
            change(id, mapOf("administrator" to true)).expect(200)
            server.database.update("UPDATE app_user SET password_hash = NULL WHERE id = ?", id)
            addIdentity(id, "rosa")

            val answer = server.administrator().delete("/admin/users/$id/identities")

            kept.compare("administration/forget-last-way-in", answer)
        }
    }

    private fun make(body: Map<String, Any>): Answer =
        server.administrator().post("/admin/users", body)

    private fun newId(username: String): String =
        make(mapOf("username" to username)).expect(201).text("id")

    private fun change(
        id: String,
        body: Map<String, Any>,
    ): Answer =
        server.administrator().patch("/admin/users/$id", body)

    private fun addIdentity(
        id: String,
        subject: String,
    ) {
        server.database.update(
            """
            INSERT INTO identity (id, user_id, issuer, subject, provider, created_at)
            VALUES (?, ?, 'https://provider.example.org', ?, 'main', 1718000000000)
            """.trimIndent(),
            "identity-of-$subject",
            id,
            subject,
        )
    }
}
