package dk.frankbille.kortopia.server.scan

/** The fields that a scan and a replay have in common, as they were sent. Every one may be missing: see [checkAnswer]. */
interface SentAnswer {

    val app: String?
    val system: String?
    val data: String?
    val answer: String?
    val card: String?
    val rule: String?
    val cards: List<String?>?
    val considered: List<ConsideredCardInput?>?
    val numbers: List<String?>?
}
