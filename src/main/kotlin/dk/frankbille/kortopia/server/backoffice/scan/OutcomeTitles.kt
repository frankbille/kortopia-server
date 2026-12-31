package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.scan.ScanOutcome

/** What each outcome is called on the pages. */
object OutcomeTitles {

    fun of(outcome: ScanOutcome): String =
        when (outcome) {
            ScanOutcome.RIGHT -> "Right"
            ScanOutcome.SAME_PICTURE -> "Same picture"
            ScanOutcome.WRONG -> "Wrong"
            ScanOutcome.ASKED -> "Asked"
            ScanOutcome.GAVE_UP -> "Gave up"
            ScanOutcome.UNKNOWN -> "Answered, not known if right"
        }
}
