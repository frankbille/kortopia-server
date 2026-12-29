package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.session.BACKOFFICE

/** A page in the menu. A page below it, such as one set below all sets, counts as the same place. */
data class MenuItem(
    val address: String,
    val title: String,
) {

    fun isHere(path: String): Boolean = path == address || (address != BACKOFFICE && path.startsWith("$address/"))
}
