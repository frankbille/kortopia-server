package dk.frankbille.kortopia.server.rate

class Asked(
    val method: String,
    val path: String,
    val query: String?,
    val headers: Map<String, String>,
    val body: ByteArray,
)
