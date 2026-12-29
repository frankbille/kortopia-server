package dk.frankbille.kortopia.contract.http

import java.net.URLEncoder

/** A form on a page of the backoffice, as a browser reads it: its address, and the fields that the page filled in. */
class HtmlForm(
    val action: String,
    val fields: Map<String, String>,
) {

    fun with(
        field: String,
        value: String,
    ): HtmlForm =
        HtmlForm(action, fields + (field to value))

    /** As from another site, which can't know what is in the page. */
    fun withoutToken(): HtmlForm =
        HtmlForm(action, fields - TOKEN)

    /** @param browser one with the cookie of the session */
    fun send(browser: Client): Answer {
        val body = fields.entries.joinToString("&") { (name, value) -> "${encode(name)}=${encode(value)}" }
        return browser.send("POST", action, body.toByteArray(), "Content-Type" to "application/x-www-form-urlencoded")
    }

    private fun encode(text: String): String =
        URLEncoder.encode(text, Charsets.UTF_8)

    companion object {

        const val TOKEN = "_csrf"

        private val FORM = Regex("""<form\b([^>]*)>(.*?)</form>""", RegexOption.DOT_MATCHES_ALL)
        private val INPUT = Regex("""<input\b([^>]*)>""")

        /** The form on the page that is sent to [action]. */
        fun on(
            page: Answer,
            action: String,
        ): HtmlForm {
            val form = FORM.findAll(page.expect(200).text)
                .firstOrNull { attribute(it.groupValues[1], "action") == action }
                ?: error("There is no form for $action on ${page.request}:\n${page.text}")
            val fields = INPUT.findAll(form.groupValues[2])
                .map { it.groupValues[1] }
                .filter { attribute(it, "name") != null }
                .associate { attribute(it, "name")!! to attribute(it, "value").orEmpty() }
            return HtmlForm(action, fields)
        }

        private fun attribute(
            tag: String,
            name: String,
        ): String? =
            Regex("""\b$name="([^"]*)"""").find(tag)?.groupValues?.get(1)
    }
}
