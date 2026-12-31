package dk.frankbille.kortopia.server.scan

/** Every field may be missing here: see [checkAnswer]. */
data class ConsideredCardInput(
    val card: String?,
    val similarity: Double?,
)
