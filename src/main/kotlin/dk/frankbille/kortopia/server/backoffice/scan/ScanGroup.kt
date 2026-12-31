package dk.frankbille.kortopia.server.backoffice.scan

/** With fewer known answers or scans than this, or fewer different cards, a share would say more than anybody knows. */
private const val FEWEST_SCANS = 30
private const val FEWEST_CARDS = 10

/**
 * How some scans went.
 *
 * @param key what they have in common, such as a language. Null when that isn't known
 */
data class ScanGroup(
    val key: String?,
    val scans: Long,
    /** How many different cards they are of. */
    val cards: Long,
    /** The same for those where the scanner answered and it is known whether that was right. */
    val knownCards: Long,
    val right: Long,
    val samePicture: Long,
    val wrong: Long,
    val asked: Long,
    val gaveUp: Long,
    /** Of the known answers: a number was read, but not that of the right card. */
    val otherNumber: Long,
) {

    /** Answers where it is known whether they were right. */
    val known
        get() = right + samePicture + wrong

    /** Are there enough of them to say a share? */
    val isKnownEnough
        get() = known >= FEWEST_SCANS && knownCards >= FEWEST_CARDS

    val isEnough
        get() = scans >= FEWEST_SCANS && cards >= FEWEST_CARDS

    val fewestScans
        get() = FEWEST_SCANS

    val fewestCards
        get() = FEWEST_CARDS
}
