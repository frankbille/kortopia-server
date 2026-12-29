package dk.frankbille.kortopia.contract.upgrade

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import org.assertj.core.api.Assertions.assertThat

/**
 * Something that was asked for before the update, and what came.
 *
 * @property newField what later versions have put last in the answer, as a phone that is out may get more than it knows
 */
class RememberedAnswer(
    private val client: Client,
    private val path: String,
    private val body: Any? = null,
    private val newField: String = "",
) {

    val before: Answer = ask()

    /** Every byte, as phones have compared and saved it. */
    fun checkThatItIsTheSame() {
        val now = ask()
        if (newField.isEmpty()) {
            assertThat(now.body).describedAs(now.request).isEqualTo(before.body)
        } else {
            assertThat(now.text).describedAs(now.request).isEqualTo(before.text.removeSuffix("}") + ",$newField}")
        }
        for (header in listOf("ETag", "Cache-Control", "Content-Type")) {
            assertThat(now.header(header)).describedAs("$header of ${now.request}").isEqualTo(before.header(header))
        }
    }

    /** A phone that shows the ETag from before the update is told that it has it already. */
    fun checkThatThePhoneHasItAlready() {
        val etag = before.header("ETag") ?: return
        val now = client.get(path, "If-None-Match" to etag)
        assertThat(now.status).describedAs(now.request).isEqualTo(304)
    }

    private fun ask(): Answer =
        if (body == null) client.get(path).expect(200) else client.post(path, body).expect(200)
}
