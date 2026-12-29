package dk.frankbille.kortopia.server.backoffice.missing

import dk.frankbille.kortopia.server.backoffice.SetCounts

/** A list of sets. */
data class MissingSetsPage(
    val head: ListHead,
    val sets: List<SetCounts>,
)
