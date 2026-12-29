package dk.frankbille.kortopia.contract.world

/**
 * A set with many invented cards that differ in which fields they have, and in which characters and numbers. They are
 * the same each time.
 *
 * Cards are saved as finished text and compared as text. So whatever changes how one of these is written shows up as a
 * card that changed.
 */
object ManyCards {

    const val COUNT = 240

    val set = mapOf(
        "id" to "en/many1",
        "name" to "Many Mosses",
        "releaseDate" to "2024-05-05",
    )

    /** Characters that programs write in different ways in JSON: as they are, or as a code. */
    private val texts = listOf(
        "Plain",
        "Pébblit Ægir ß",
        "ペブリット こけ",
        "\"quoted\" \\ and / slashed",
        "<b>&amp;</b> 'single' = +",
        "tab\tline\nreturn\rback\bfeed\u000C",
        "control \u0001 \u001F \u007F \u0085",
        "nothing \u0000 there",
        "separators \u2028 \u2029 \uFEFF",
        "outside the first plane 🌿 𝔐",
        "e\u0301 in two parts",
        "  spaces around  ",
    )

    /** Numbers that change when they are read as another kind and written again. */
    private val numbers = listOf(
        "0",
        "-0",
        "60",
        "1.0",
        "1.50",
        "0.1",
        "1e3",
        "1E-7",
        "12345678901",
        "123456789012345678901234567890",
        "3.14159265358979323846",
    )

    val cards: List<String> = (0 until COUNT).map(::card)

    private fun card(number: Int): String {
        val fields = buildList {
            add("id" to quoted("en/many1-%03d".format(number)))
            add("set" to quoted("en/many1"))
            add("name" to quoted("${text(number)} $number"))
            add("number" to quoted("%03d".format(number)))
            if (number % 2 == 0) add("printed" to quoted("$number/${COUNT}"))
            if (number % 3 == 0) add("position" to number.toString())
            if (number % 3 == 1) add("names" to names(number))
            if (number % 4 != 0) add("versions" to """["normal", "reverse", ${quoted("holo $number")}]""")
            if (number % 5 == 0) add("illustrator" to quoted(text(number / 5)))
            if (number % 5 == 1) add("rarity" to quoted(text(number / 5)))
            if (number % 5 == 2) add("category" to quoted(text(number / 5)))
            if (number % 7 == 0) add("reprinted" to "true")
            if (number % 7 == 1) add("stamped" to "true")
            if (number % 4 == 1) add("references" to references(number))
            if (number % 3 == 2) add("extra" to extra(number))
        }
        // In another order for each card, as it isn't to matter.
        val turned = fields.drop(number % fields.size) + fields.take(number % fields.size)
        return turned.joinToString(", ", "{", "}") { (name, value) -> "\"$name\": $value" }
    }

    private fun names(number: Int): String =
        """{"ja": ${quoted(text(number + 1))}, "da": ${quoted(text(number + 2))}}"""

    private fun references(number: Int): String =
        """
        [{"id": "$number", "source": "cardmarket"},
         {"version": ${quoted(text(number).filterNot(Char::isISOControl))}, "source": "tcgdex", "id": "m-$number"}]
        """.trimIndent().replace("\n", "")

    private fun extra(number: Int): String =
        """
        {"zone": ${quoted(text(number))}, "hp": ${numbers[number % numbers.size]}, "none": null, "empty": {},
         "list": [], "inside": {"b": [true, false, ${numbers[(number + 4) % numbers.size]}],
         "a": {"y": 1, "x": ${quoted(text(number + 5))}}}}
        """.trimIndent().replace("\n", "")

    private fun text(number: Int): String =
        texts[number % texts.size]

    /** Only what JSON demands is written as a code, whatever the library the tests use would do. */
    private fun quoted(text: String): String =
        text.map { character ->
            when {
                character == '"' || character == '\\' -> "\\$character"
                character < ' ' -> "\\u%04x".format(character.code)
                else -> character.toString()
            }
        }.joinToString("", "\"", "\"")
}
