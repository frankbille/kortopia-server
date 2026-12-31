package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.backoffice.Choice
import java.util.Locale

/** Similarities are saved in ten-thousandths. */
private const val WHOLE = 10_000.0

/**
 * What the scanner has a limit for. The names are in the address.
 *
 * [limit] is the one that the app has now for answering by the picture: `ScanTracker.swift` in the app. It is only shown,
 * so nothing here is wrong if it isn't changed together with the app, but for the mark on the page.
 */
enum class LimitMeasure(
    val key: String?,
    val title: String,
    /** How much of it is a line in the table. */
    val step: Int,
    /** What is below the first or above the last of these is one line. */
    val lowest: Int,
    val highest: Int,
    val limit: Int,
) {

    SIMILARITY(null, "How alike", step = 200, lowest = 4000, highest = 9800, limit = 7000),
    MARGIN("ahead", "How far ahead of the next", step = 100, lowest = 0, highest = 2000, limit = 500),
    FRAMES("frames", "How many frames", step = 1, lowest = 1, highest = 30, limit = 4),
    ;

    fun describe(value: Int): String =
        if (this == FRAMES) value.toString() else String.format(Locale.ENGLISH, "%.2f", value / WHOLE)

    companion object {

        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: SIMILARITY

        fun buildChoices(
            here: LimitMeasure,
            buildAddress: (LimitMeasure) -> String,
        ) = entries.map { Choice(it.title, buildAddress(it), it == here) }
    }
}
