package dk.frankbille.kortopia.server.portfolio.copy

/** The app's own copy of what identifies a card. It is stored as JSON and given back as it is. */
data class SavedCard(
    val id: String,
    val name: String,
    val number: String,
    val setID: String,
    val setName: String,
    val image: String?,
    val versions: List<String>,
)
