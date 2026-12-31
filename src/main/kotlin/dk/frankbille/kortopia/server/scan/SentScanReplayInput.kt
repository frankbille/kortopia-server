package dk.frankbille.kortopia.server.scan

/** Every field may be missing here, as in [SentScanInput]. */
data class SentScanReplayInput(
    val scan: String?,
    override val app: String?,
    override val system: String?,
    override val data: String?,
    override val answer: String?,
    override val card: String?,
    override val rule: String?,
    override val cards: List<String?>?,
    override val considered: List<ConsideredCardInput?>?,
    override val numbers: List<String?>?,
) : SentAnswer
