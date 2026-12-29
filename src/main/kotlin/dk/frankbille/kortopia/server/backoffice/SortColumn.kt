package dk.frankbille.kortopia.server.backoffice

/** The head of a column, which is a link that orders the table by it. */
data class SortColumn(
    val title: String,
    val address: String,
    val isNumber: Boolean,
    /** As `aria-sort` says it, for the column that the table is ordered by. */
    val order: String?,
)
