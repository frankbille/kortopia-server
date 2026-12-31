package dk.frankbille.kortopia.server.scan

/** An answer, with what is known about its scan. */
data class AnswerToJudge(
    val answer: ScannerAnswer,
    val truth: KnownTruth,
)
