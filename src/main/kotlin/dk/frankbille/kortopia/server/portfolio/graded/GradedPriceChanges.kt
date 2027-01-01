package dk.frankbille.kortopia.server.portfolio.graded

import dk.frankbille.kortopia.server.price.graded.GradedPriceSeries

class GradedPriceChanges(
    val cursor: String,
    val isMore: Boolean,
    val prices: List<GradedPriceSeries>,
)
