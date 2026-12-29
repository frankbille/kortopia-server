package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.validation.parseDay
import java.time.LocalDate

/** A set as it is stored, without its cards. */
data class SetInfo(
    val id: String,
    val language: String,
    val name: String,
    val names: List<OtherName>,
    val series: String?,
    val code: String?,
    val released: String?,
    val official: Long?,
    val changed: Long,
    val isRemoved: Boolean,
) {

    val address
        get() = PageAddresses.set(id)

    val releaseDay: LocalDate?
        get() = released?.let(::parseDay)
}
