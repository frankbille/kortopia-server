package dk.frankbille.kortopia.server.delivery

private const val KILOBYTE = 1024

/** [bytes] is for all lines together, unpacked. */
data class DeliveryLimits(
    val bytes: Long = 1024L * KILOBYTE * KILOBYTE,
    val bytesOfALine: Int = 256 * KILOBYTE,
    val lines: Int = 500_000,
)
