package dk.frankbille.kortopia.server.scan

/** What could be read of a request, and what couldn't. */
class ReadScans<T>(
    val items: List<T>,
    val refused: List<RefusedScan>,
)
