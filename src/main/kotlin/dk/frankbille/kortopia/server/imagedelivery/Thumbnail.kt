package dk.frankbille.kortopia.server.imagedelivery

import dk.frankbille.kortopia.server.image.ImageDescription

/** A small picture that the server made of a large one. */
class Thumbnail(
    val description: ImageDescription,
    val content: ByteArray,
)
