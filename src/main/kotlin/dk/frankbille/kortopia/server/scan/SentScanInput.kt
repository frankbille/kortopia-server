package dk.frankbille.kortopia.server.scan

/** Every field may be missing here, although the contract says otherwise: one bad scan is refused by itself. */
data class SentScanInput(
    val id: String?,
    val revision: Int?,
    val at: Long?,
    override val app: String?,
    override val system: String?,
    val device: String?,
    override val data: String?,
    override val answer: String?,
    override val card: String?,
    override val rule: String?,
    val frames: Int?,
    override val cards: List<String?>?,
    override val considered: List<ConsideredCardInput?>?,
    override val numbers: List<String?>?,
    val truth: String?,
    val rightCard: String?,
) : SentAnswer
