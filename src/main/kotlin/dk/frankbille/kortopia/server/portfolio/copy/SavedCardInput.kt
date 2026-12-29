package dk.frankbille.kortopia.server.portfolio.copy

/** Every field may be missing here: see [checkCard]. */
data class SavedCardInput(
    val id: String?,
    val name: String?,
    val number: String?,
    val setID: String?,
    val setName: String?,
    val image: String?,
    val versions: List<String?>?,
)
