package dk.frankbille.kortopia.server.portfolio.value

class PortfolioValueChanges(
    val cursor: String,
    val isMore: Boolean,
    val days: List<ChangedValueDay>,
)
