package dk.frankbille.kortopia.server.backoffice

/** Something to choose between above a list, as an ordinary link. */
data class Choice(
    val title: String,
    val address: String,
    val isHere: Boolean,
    val count: Long? = null,
)
