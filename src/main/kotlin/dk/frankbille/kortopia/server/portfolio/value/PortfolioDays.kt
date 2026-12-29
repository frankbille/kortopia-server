package dk.frankbille.kortopia.server.portfolio.value

import java.time.Instant
import java.time.ZoneId

/** Cardmarket makes its prices at night and dates them in this zone, so a day of a portfolio begins and ends there too. */
val ZONE: ZoneId = ZoneId.of("Europe/Berlin")

/** The day a time is on, counted from 1970. */
fun dayOf(time: Long): Long =
    Instant
        .ofEpochMilli(time)
        .atZone(ZONE)
        .toLocalDate()
        .toEpochDay()
