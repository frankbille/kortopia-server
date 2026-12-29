package dk.frankbille.kortopia.server.catalog

import java.sql.ResultSet

// What the backoffice and the portfolio still use, until they are written again.

fun ResultSet.amount(column: Int): Long? = getLong(column).takeUnless { wasNull() }

fun dayText(epochDay: Long): String = java.time.LocalDate.ofEpochDay(epochDay).toString()
