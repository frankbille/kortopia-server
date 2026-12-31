package dk.frankbille.kortopia.server.backoffice.scan

/** How many right or wrong answers had exactly this value. */
data class MeasuredCount(
    val value: Int,
    val isRight: Boolean,
    val scans: Long,
)
