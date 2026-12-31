package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.scan.ScanOutcome

/** How many scans went one way with one version, and another way with the other. */
data class OutcomePair(
    val older: ScanOutcome,
    val newer: ScanOutcome,
    val scans: Long,
)
