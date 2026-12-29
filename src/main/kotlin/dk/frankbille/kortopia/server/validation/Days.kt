package dk.frankbille.kortopia.server.validation

import java.time.LocalDate

private val DAY = Regex("\\d{4}-\\d{2}-\\d{2}")

/**
 * A day written as `2026-12-28`, or null. Only with four digits for the year: [LocalDate.parse] takes more, with a sign.
 */
fun parseDay(text: String): LocalDate? =
    text
        .takeIf(DAY::matches)
        ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
