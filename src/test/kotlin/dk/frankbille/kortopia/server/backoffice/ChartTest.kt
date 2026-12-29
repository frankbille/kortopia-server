package dk.frankbille.kortopia.server.backoffice

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** The charts, and how it is judged whether a day came only in part. */
class ChartTest {

    private fun covers(
        lowest: Long,
        highest: Long,
    ) = ChartScale(1, 10, lowest, highest).also { scale ->
        val what = "$lowest to $highest: ${scale.marks}"
        assertThat(scale.marks).describedAs(what).hasSize(5)
        assertThat(
            scale.marks
                .zipWithNext {
                    above,
                    below,
                    ->
                    above - below
                }.distinct(),
        ).describedAs(what).singleElement().matches {
            it >
                0
        }
        assertThat(scale.marks.first()).describedAs(what).isGreaterThanOrEqualTo(highest)
        assertThat(scale.marks.last()).describedAs(what).isBetween(0, lowest)
        assertThat(scale.placeAmount(scale.marks.first())).isEqualTo("0")
        assertThat(scale.placeAmount(scale.marks.last())).isEqualTo("250")
    }

    private fun lines(
        points: Map<Long, Long>,
        first: Long = 1,
        last: Long = 5,
        gaps: List<Long> = emptyList(),
    ) = Chart.lines(
        "Pebblit",
        first,
        last,
        listOf(ChartSeries("Usual price", "main", points), ChartSeries("Lowest offer", "other", emptyMap())),
        gaps,
        Format::scale,
    )

    private fun judge(
        vararg days: Pair<Long, Map<String, Long>>,
        language: String? = null,
        until: Long = 0,
    ) = PriceDayRule.judge(
        days.associate { (day, row) ->
            day to
                row.mapValues { DayTotals(prices = it.value, value = it.value * 10) }
        },
        language,
        until,
    )

    private fun usual(
        day: Long,
        count: Long = 10,
    ) = day to mapOf("en" to count)

    @Nested
    inner class Charts {

        @Test
        fun `the marks cover the amounts and are equally far apart`() {
            for ((lowest, highest) in listOf(
                0L to 0L,
                0L to 1L,
                0L to 100L,
                7L to 7L,
                99L to 101L,
                1234L to 98_765L,
                100_000L to 100_001L,
                0L to 200_000_000_000_000L,
                199_999_999_999_999L to 200_000_000_000_000L,
            )) {
                covers(lowest, highest)
            }
            assertThat(covers(0, 100).marks).containsExactly(100, 75, 50, 25, 0)
        }

        @Test
        fun `one day is in the middle, and more are from side to side`() {
            val one = ChartScale(5, 5, 0, 10)
            assertThat(one.placeDay(5)).isEqualTo("500")
            assertThat(one.days).containsExactly(5)
            assertThat(ChartScale(5, 6, 0, 10).days).containsExactly(5, 6)
            val month = ChartScale(1, 31, 0, 10)
            assertThat(month.days).containsExactly(1, 16, 31)
            assertThat(listOf(1L, 16L, 31L).map(month::placeDay)).containsExactly("0", "500", "1000")
        }

        @Test
        fun `only days that follow each other are joined, and a day by itself is a dot`() {
            val chart = lines(mapOf(1L to 0L, 2L to 400L, 4L to 200L))!!
            assertThat(chart.lines.map { it.name }).containsExactly("Usual price")
            assertThat(chart.lines.single().path).isEqualTo("M0 250L250 0M750 125h0")
            assertThat(chart.marks).containsExactly("4", "3", "2", "1", "0")
            assertThat(chart.days).containsExactly("2 Jan 1970", "4 Jan 1970", "6 Jan 1970")
        }

        @Test
        fun `what never changed is in the middle, on a scale that can be read`() {
            val chart = lines(mapOf(1L to 416_975L, 2L to 416_975L))!!
            assertThat(chart.marks).containsExactly("4,750", "4,500", "4,250", "4,000", "3,750")
            assertThat(chart.lines.single().path).isEqualTo("M0 145.1L250 145.1")
            assertThat(lines(mapOf(1L to 100L), last = 1)!!.lines.single().path).matches("M100 [0-9.]+H900")
            assertThat(lines(mapOf(1L to 0L, 2L to 0L))!!.lines.single().path).isEqualTo("M0 250L250 250")
        }

        @Test
        fun `without amounts there is no chart, and a gap is shaded within the picture`() {
            assertThat(lines(emptyMap())).isNull()
            assertThat(Chart.bars("Pebblit", 1, 5, emptyMap(), listOf(1L), Format::scale)).isNull()
            val chart = lines(mapOf(2L to 100L), gaps = listOf(1L, 3L, 5L, 9L))!!
            assertThat(chart.gaps).isEqualTo("M0.0 0H125.0V250H0.0ZM375.0 0H625.0V250H375.0ZM875.0 0H1000.0V250H875.0Z")
        }

        @Test
        fun `bars begin at 0`() {
            val chart =
                Chart.bars(
                    "Pebblit",
                    1,
                    3,
                    mapOf(1L to 4000L, 2L to 2000L, 3L to 4000L),
                    emptyList(),
                    Format::scale,
                )!!
            assertThat(chart.scale.marks.last()).isZero()
            assertThat(chart.bars).isEqualTo("M0.0 250V0H200.0V250ZM300.0 250V125H700.0V250ZM800.0 250V0H1000.0V250Z")
            assertThat(
                Chart.bars("Pebblit", 1, 1, mapOf(1L to 0L), emptyList(), Format::scale)!!.bars,
            ).isEqualTo("M100.0 250V250H900.0V250Z")
        }
    }

    @Nested
    inner class JudgingDays {

        @Test
        fun `every day is there from the first until the last expected, also those without prices`() {
            assertThat(judge()).isEmpty()
            val days = judge(usual(1), usual(3), until = 5)
            assertThat(days.map { it.day }).containsExactly(1, 2, 3, 4, 5)
            assertThat(days.map { it.isMissing }).containsExactly(false, true, false, true, true)
            assertThat(days.filter { it.isPart }).isEmpty()
            assertThat(judge(usual(3), until = 1).map { it.day }).containsExactly(3)
        }

        @Test
        fun `under four fifths of the usual is a part, and each language is looked at by itself`() {
            fun last(count: Long) = judge(usual(1, 100), usual(2, 100), usual(3, count)).last()
            assertThat(last(80).isPart).isFalse()
            assertThat(last(79).tooFew).containsExactly(TooFew("en", 79, 100))
            assertThat(last(1000).isPart).isFalse()
            // One strange day changes nothing.
            assertThat(
                judge(usual(1), usual(2), usual(3, 1), usual(4, 8)).map {
                    it.isPart
                },
            ).containsExactly(false, false, true, false)

            val both = mapOf("en" to 1000L, "ja" to 10L)
            val rows = arrayOf(1L to both, 2L to both, usual(3, 1000))
            assertThat(judge(*rows).last().tooFew).containsExactly(TooFew("ja", 0, 10))
            assertThat(judge(*rows, language = "en").last().isPart).isFalse()
            val japanese = judge(*rows, language = "ja")
            assertThat(japanese.last().isMissing).isTrue()
            assertThat(judge(usual(1), 2L to both, language = "ja").map { it.day }).containsExactly(2)
        }
    }
}
