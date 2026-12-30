package dk.frankbille.kortopia.server.portfolio

data class Local(
    val card: String,
    val version: String,
    val condition: String,
    val grading: Map<String, String>? = null,
)
