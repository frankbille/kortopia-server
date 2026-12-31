package dk.frankbille.kortopia.server.scan

class RefusedScan(
    /** As it was sent, or empty. */
    val id: String,
    val code: String,
    val detail: String,
)
