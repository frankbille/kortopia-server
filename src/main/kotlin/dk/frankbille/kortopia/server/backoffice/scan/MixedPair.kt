package dk.frankbille.kortopia.server.backoffice.scan

/** Two cards that were taken for each other. */
data class MixedPair(
    val firstId: String,
    val secondId: String,
    val scans: Long,
    /** The scanner answered with the other one. */
    val answered: Long,
    /** It asked which of them it was. */
    val asked: Long,
    /** In how many of them the two looked the same, which is all or none unless a picture was replaced. */
    val samePicture: Long,
) {

    val isSamePicture
        get() = samePicture > 0
}
