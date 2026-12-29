package dk.frankbille.kortopia.contract.document

/** Something that can be asked for in `api/openapi.yaml`, and the statuses it can be answered with. */
data class Operation(
    val method: String,
    val path: String,
    val name: String,
    val statuses: Set<Int>,
) {

    private val address = Regex(
        path.split(Regex("""\{\w+}""")).joinToString("[^/]+") { Regex.escape(it) },
    )

    /** Is this what was asked for, in a request such as `GET /api/v1/cards/en/moss1-001?v=1`? */
    fun isIn(request: String): Boolean {
        val (method, address) = request.split(' ', limit = 2)
        return method == this.method && this.address.matches(address.removePrefix("/api/v1").substringBefore('?'))
    }

    override fun toString(): String =
        "$method $path"
}
