package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.provider.FakeProvider
import org.assertj.core.api.Assertions.assertThat
import org.springframework.web.util.HtmlUtils
import java.net.HttpCookie
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers

/** A page as the browser got it. */
class Page(
    val status: Int,
    val headers: java.net.http.HttpHeaders,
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
            .map {
                HtmlUtils.htmlUnescape(it.groupValues[1])
            }.toList()

    /** What is hidden in the form that is sent to [action], such as the token. */
    fun form(action: String): Map<String, String> {
        val form =
            Regex(
                "<form[^>]*action=\"${Regex.escape(action)}\".*?</form>",
                RegexOption.DOT_MATCHES_ALL,
            ).find(html)?.value
                ?: error("No form to $action")
        return Regex("<input[^>]*name=\"([^\"]*)\"[^>]*value=\"([^\"]*)\"").findAll(form).associate {
            it.groupValues[1] to
                HtmlUtils.htmlUnescape(it.groupValues[2])
        }
    }

    private fun text(html: String) =
        HtmlUtils.htmlUnescape(html.replace(Regex("<[^>]*>"), " ")).replace(Regex("\\s+"), " ").trim()
}

/** Somebody with a browser. It keeps cookies, doesn't follow redirects by itself, and checks what is true for every page. Addresses are whole, with `/backoffice`. */
class Browser(
    private val server: Server,
) {
    val cookies = HashMap<String, String>()

    fun get(
        address: String,
        vararg headers: Pair<String, String>,
    ) = send("GET", address, null, *headers)

    /** Sends the form on [page] that goes to [action], as a click on its button does. */
    fun submit(
        page: Page,
        action: String,
        vararg fields: Pair<String, String>,
    ) = post(
        action,
        page.form(action) + fields,
    )

    fun post(
        address: String,
        fields: Map<String, String> = emptyMap(),
        vararg headers: Pair<String, String>,
    ) = send("POST", address, fields.entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }, *headers)

    private fun send(
        method: String,
        address: String,
        body: String?,
        vararg headers: Pair<String, String>,
    ): Page {
        val request =
            HttpRequest
                .newBuilder(URI("http://localhost:${server.port}$address"))
                .method(
                    method,
                    if (body ==
                        null
                    ) {
                        HttpRequest.BodyPublishers.noBody()
                    } else {
                        HttpRequest.BodyPublishers.ofString(body)
                    },
                )
        if (body != null) request.header("Content-Type", "application/x-www-form-urlencoded")
        if (cookies.isNotEmpty()) {
            request.header(
                "Cookie",
                cookies.entries.joinToString("; ") { "${it.key}=${it.value}" },
            )
        }
        headers.forEach { (name, value) -> request.header(name, value) }
        val response = Server.http.send(request.build(), BodyHandlers.ofString())
        for (line in response.headers().allValues("Set-Cookie")) {
            val cookie = HttpCookie.parse(line).single()
            assertThat(line).contains("HttpOnly").contains("SameSite=Lax")
            if (cookie.maxAge == 0L) cookies.remove(cookie.name) else cookies[cookie.name] = cookie.value
        }
        val page = Page(response.statusCode(), response.headers(), response.body())
        if (response
                .headers()
                .firstValue("Content-Type")
                .orElse("")
                .startsWith("text/html")
        ) {
            check(page)
        }
        return page
    }

    private fun check(page: Page) {
        assertThat(
            page.headers.firstValue("Content-Security-Policy").get(),
        ).contains("default-src 'none'").contains("frame-ancestors 'none'").doesNotContain("unsafe")
        assertThat(page.headers.firstValue("Cache-Control").get()).isEqualTo("no-store")
        // Nothing from other sites, and nothing the rule above would stop the browser from using.
        assertThat(
            Regex("\\s(src|href|action)=\"([^\"]*)\"").findAll(page.html).map { it.groupValues[2] }.toList(),
        ).allMatch {
            it.startsWith("/backoffice") ||
                it.startsWith("#")
        }
        assertThat(
            page.html,
        ).doesNotContain("<script").doesNotContain(" style=").doesNotContain("<style").doesNotContain("th:")
        // A form that changes something without a token would never work.
        assertThat(
            Regex("<form[^>]*method=\"post\"").findAll(page.html).count(),
        ).isEqualTo(Regex("name=\"_csrf\"").findAll(page.html).count())
    }

    /** From the button on the sign-in page, over the provider, and back to where the server sends the browser. */
    fun signIn(
        provider: FakeProvider,
        id: String = "home",
    ): Page {
        val start = get("/backoffice/sign-in/$id")
        assertThat(start.status).describedAs(start.html).isEqualTo(303)
        return back(provider.approve(start.location!!), id)
    }

    /** Sent back by the provider with this query. */
    fun back(
        query: Map<String, String>,
        id: String = "home",
    ) = get("/api/v1/auth/oidc/$id/callback?" + query.entries.joinToString("&") { "${it.key}=${encode(it.value)}" })

    private fun encode(text: String) = URLEncoder.encode(text, Charsets.UTF_8)
}
