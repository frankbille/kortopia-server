package dk.frankbille.kortopia.server.card

data class CatalogChanges(
    val cursor: String,
    val hasMore: Boolean,
    val changes: List<CatalogChange>,
)
