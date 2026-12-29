package dk.frankbille.kortopia.server.image.delivery

import dk.frankbille.kortopia.server.delivery.requireInLine

object PictureRules {

    private const val SMALLEST = 16
    private const val LARGEST = 3000

    fun checkSize(
        width: Int,
        height: Int,
    ) = requireInLine(width in SMALLEST..LARGEST && height in SMALLEST..LARGEST) {
        "A picture is from ${SMALLEST}x$SMALLEST to ${LARGEST}x$LARGEST"
    }
}
