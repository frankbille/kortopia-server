package dk.frankbille.kortopia.server.backoffice.user

import dk.frankbille.kortopia.server.portfolio.ValueNow

/** What [PortfolioNumbers] are made of. Never on a page. */
class ExactPortfolio(
    val languages: List<LanguageCount>,
    val values: List<ValueNow>,
)
