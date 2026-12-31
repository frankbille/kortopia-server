package dk.frankbille.kortopia.server.backoffice.scan

/** From this value to the next line. */
data class LimitRow(
    val title: String,
    /** The scanner's own limit is here now. */
    val isLimit: Boolean,
    val right: Long,
    val wrong: Long,
    /** How many that is, compared with the other lines, as the path of a picture. */
    val rightBar: String,
    val wrongBar: String,
    /** Right answers that a limit here would have made into something else. Null where there can't be one. */
    val rightMoved: Long?,
    val wrongMoved: Long?,
)
