package dk.frankbille.kortopia.server.scan

/** Whether the number on the card was read in the saved picture. */
enum class NumberReading {
    /** No number was read. */
    NONE,

    /** That of the right card was read. */
    RIGHT,

    /** Only others were read. */
    OTHER,

    /** Some number was read, but there is nothing to compare it with. */
    READ,
}
