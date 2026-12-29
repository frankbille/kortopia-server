package dk.frankbille.kortopia.server.backoffice.overview

import dk.frankbille.kortopia.server.backoffice.Format

/** A number of rows. When there are very many, it is only roughly known: [isAbout], or at least that many. */
data class RowCount(
    val number: Long,
    val isAbout: Boolean = false,
    val isAtLeast: Boolean = false,
) {

    val text: String
        get() =
            when {
                isAbout -> Format.about(number)
                isAtLeast -> "more than ${Format.number(number)}"
                else -> Format.number(number)
            }
}
