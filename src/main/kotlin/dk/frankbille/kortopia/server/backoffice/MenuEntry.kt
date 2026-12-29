package dk.frankbille.kortopia.server.backoffice

/** A [MenuItem] as one page shows it. */
data class MenuEntry(
    val address: String,
    val title: String,
    val isHere: Boolean,
)
