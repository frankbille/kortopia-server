package dk.frankbille.kortopia.server.portfolio.copy

/** A copy that is in the database, and is to be something else. */
class ChangedCopy(
    val id: String,
    val state: CopyState,
)
