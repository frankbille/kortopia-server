package dk.frankbille.kortopia.server.backoffice

import org.springframework.web.util.HtmlUtils
import java.net.http.HttpHeaders

/** A page as the browser got it. */
class Page(
    val status: Int,
    val headers: HttpHeaders,
    val html: String,
) {
    val location: String? get() = headers.firstValue("Location").orElse(null)

    /** What a person reads: the main part without the tags. */
    val text: String get() = text(html.substringAfter("<main").substringAfter('>').substringBefore("</main>"))

    /** Each row of each table, as the texts of its cells. */
    val rows: List<List<String>>
        get() =
            Regex("<tr.*?</tr>", RegexOption.DOT_MATCHES_ALL)
                .findAll(html)
                .map { row ->
                    Regex(
                        "<t[dh].*?</t[dh]>",
                        RegexOption.DOT_MATCHES_ALL,
                    ).findAll(row.value).map { text(it.value) }.toList()
                }.toList()

    val links: List<String> get() =
        Regex("href=\"([^\"]*)\"")
            .findAll(html)
            .map { HtmlUtils.htmlUnescape(it.groupValues[1]) }
            .toList()

    /** What is hidden in the form that is sent to [action], such as the token. */
    fun form(action: String): Map<String, String> {
        val form =
            Regex(
                "<form[^>]*action=\"${Regex.escape(action)}\".*?</form>",
                RegexOption.DOT_MATCHES_ALL,
            ).find(html)?.value
                ?: error("No form to $action")
        return Regex("<input[^>]*name=\"([^\"]*)\"[^>]*value=\"([^\"]*)\"").findAll(form).associate {
            it.groupValues[1] to HtmlUtils.htmlUnescape(it.groupValues[2])
        }
    }

    private fun text(html: String) =
        HtmlUtils.htmlUnescape(html.replace(Regex("<[^>]*>"), " ")).replace(Regex("\\s+"), " ").trim()
}
