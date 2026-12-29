package dk.frankbille.kortopia.server.price

data class PriceHistory(
    val cardId: String,
    val prices: List<HistoricPrice>,
)
