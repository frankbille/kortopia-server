package dk.frankbille.kortopia.server.backoffice.card

/** One correction that is there now, with what the source says, who made it and when. */
data class CorrectionRow(
    val key: String,
    /** For an added version: the version. Null for a field. */
    val version: String?,
    val title: String,
    /** The corrected value. Null when the field is made empty. */
    val value: String?,
    /** What the source says now. Null when it says nothing. */
    val delivered: String?,
    val who: String,
    val at: Long,
    /** The source says the same now, so the correction is no longer needed. Said as a quiet note. */
    val redundantNotice: String?,
    /** The source says something new since the correction was made, with both values. It needs attention. */
    val sourceNotice: String?,
)
