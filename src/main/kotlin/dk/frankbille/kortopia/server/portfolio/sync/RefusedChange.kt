package dk.frankbille.kortopia.server.portfolio.sync

class RefusedChange(
    /** As it was sent, or empty. */
    val id: String,
    val code: String,
    val detail: String,
)
