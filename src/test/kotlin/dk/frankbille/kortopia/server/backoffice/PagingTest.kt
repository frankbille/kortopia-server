package dk.frankbille.kortopia.server.backoffice

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.thymeleaf.context.Context
import org.thymeleaf.spring6.SpringTemplateEngine
import java.util.Locale

class PagingTest {
    private fun paging(
        asked: String?,
        total: Long,
        path: String = "/backoffice/cards",
        query: Map<String, Array<String>> = emptyMap(),
    ) = Paging(asked, total, 50, path, query)

    @Test
    fun `any page number leads to a page of the list`() {
        val asked = listOf(null, "", "x", "0", "-3", "1", "2", "3", "4", "${Long.MAX_VALUE}", "99999999999999999999")
        assertThat(asked.map { paging(it, 101).page }).containsExactly(1, 1, 1, 1, 1, 1, 2, 3, 3, 3, 1)
        assertThat(paging("3", 101).offset).isEqualTo(100)
        for (total in listOf(0L, 1L, 50L)) {
            assertThat(
                paging("9", total).let {
                    Triple(it.pages, it.page, it.offset)
                },
            ).isEqualTo(Triple(1L, 1L, 0L))
        }
        assertThat(paging("${Long.MAX_VALUE}", Long.MAX_VALUE).offset).isBetween(0, Long.MAX_VALUE)
    }

    @Test
    fun `the links keep what else was asked for, and stay here`() {
        val paging =
            paging(
                "2",
                101,
                query =
                    mapOf(
                        "q" to arrayOf("moss & \"hollow\"#"),
                        "set" to arrayOf("en/moss1", "en/moss2"),
                        "page" to arrayOf("2"),
                        "_csrf" to arrayOf("secret"),
                    ),
            )
        assertThat(
            paging.next,
        ).isEqualTo("/backoffice/cards?q=moss+%26+%22hollow%22%23&set=en%2Fmoss1&set=en%2Fmoss2&page=3")
        assertThat(paging.previous).endsWith("&page=1")
        assertThat(paging("1", 101).previous).isNull()
        assertThat(paging("3", 101).next).isNull()
        for (path in listOf("//evil.example.org", "https://evil.example.org", "/backofficex", "")) {
            assertThat(paging("1", 101, path = path).next).isEqualTo("/backoffice?page=2")
        }
    }

    @Test
    fun `the pager shows where one is, and nothing when there is one page`() {
        fun render(paging: Paging) =
            Backoffice.server
                .bean<SpringTemplateEngine>()
                .process(
                    "backoffice/pager",
                    setOf("pager"),
                    Context(
                        Locale.ENGLISH,
                        mapOf(
                            "paging" to paging,
                            "format" to Format,
                        ),
                    ),
                )

        assertThat(render(paging("1", 50)).trim()).isEmpty()
        val middle =
            Page(
                200,
                java.net.http.HttpHeaders
                    .of(emptyMap()) { _, _ -> true },
                render(
                    paging(
                        "3",
                        12_345,
                        query =
                            mapOf("q" to arrayOf("<b>")),
                    ),
                ),
            )
        assertThat(
            middle.html,
        ).contains("Page 3 of 247 · 12,345 in total", "Previous", "Next").doesNotContain("<b>", "th:")
        assertThat(
            middle.links,
        ).containsExactly("/backoffice/cards?q=%3Cb%3E&page=2", "/backoffice/cards?q=%3Cb%3E&page=4")
        assertThat(render(paging("1", 101))).contains("Next").doesNotContain("Previous")
        assertThat(render(paging("3", 101))).contains("Previous").doesNotContain("Next")
    }
}
