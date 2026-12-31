package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.scan.ScanOutcome

/** Two versions of the scanner on the same scans. */
class ScanComparison(
    val older: ScannerVersion,
    val newer: ScannerVersion,
    /** How many different cards the scans are of. */
    val cards: Long,
    private val pairs: List<OutcomePair>,
) {

    val scans = pairs.sumOf { it.scans }

    val rows: List<ComparedOutcomeRow> =
        ScanOutcome.entries
            .map { outcome ->
                ComparedOutcomeRow(
                    outcome = OutcomeTitles.of(outcome),
                    older = pairs.filter { it.older == outcome }.sumOf { it.scans },
                    newer = pairs.filter { it.newer == outcome }.sumOf { it.scans },
                )
            }.filter { it.older + it.newer > 0 }

    /** Those that didn't go the same way, the most first. */
    val changes: List<OutcomeChangeRow> =
        pairs
            .filter { it.older != it.newer }
            .sortedWith(compareByDescending<OutcomePair> { it.scans }.thenBy { it.older }.thenBy { it.newer })
            .map { OutcomeChangeRow(OutcomeTitles.of(it.older), OutcomeTitles.of(it.newer), it.scans) }

    val group
        get() = ScanGroup(null, scans, cards, cards, 0, 0, 0, 0, 0, 0)
}
