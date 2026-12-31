package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.backoffice.Choice
import dk.frankbille.kortopia.server.backoffice.Paging

data class MixedUpPage(
    val all: ScanGroup,
    val apps: List<Choice>?,
    val kinds: List<Choice>,
    val rows: List<MixedPairRow>,
    val paging: Paging,
)
