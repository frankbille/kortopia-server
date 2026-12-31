package dk.frankbille.kortopia.server.scan

/** A card that the scanner compared the picture with, and how alike it was in ten-thousandths. */
data class ConsideredCard(
    val cardId: String,
    val similarity: Int,
)
