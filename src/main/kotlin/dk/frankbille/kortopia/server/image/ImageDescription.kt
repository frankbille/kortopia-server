package dk.frankbille.kortopia.server.image

/** What a file with a picture is. */
data class ImageDescription(
    /** Of the content. It is also the name of the file. */
    val sha256: String,
    val contentType: String,
    val bytes: Int,
    val width: Int,
    val height: Int,
    /** The server made it from the large one. */
    val isDerived: Boolean,
)
