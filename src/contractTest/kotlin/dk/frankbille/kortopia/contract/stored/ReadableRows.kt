package dk.frankbille.kortopia.contract.stored

import dk.frankbille.kortopia.contract.kept.Checksum
import dk.frankbille.kortopia.contract.kept.Disguise
import dk.frankbille.kortopia.contract.world.Drawings
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Shows what is saved in the database so that it is the same each time: times as how far they are from now, checksums
 * as what they are the checksum of, and only the length of what is random or sealed.
 */
class ReadableRows {

    private val disguise = Disguise()

    /** From now on, [value] is shown as `<name>`, and its checksum as `<SHA-256 of name>`. */
    fun call(
        value: String,
        name: String,
    ) {
        disguise.call(value, name)
        disguise.call(Checksum.of(value), "SHA-256 of $name")
    }

    /** From now on, this checksum of a picture is shown as `<name>`. */
    fun callPicture(
        sha256: String,
        name: String,
    ) {
        disguise.call(sha256, name)
        disguise.call(sha256.take(16), "the version of $name")
    }

    fun text(rows: StoredRows): String =
        rows.text(::shown)

    private fun shown(
        table: String,
        row: Map<String, Any?>,
        column: String,
    ): String {
        val value = row[column]
        return when {
            value == null -> "-"
            value is ByteArray -> "<${value.size} bytes with SHA-256 ${Drawings.sha256(value)}>"
            value is Long && column in TIMES -> time(value)
            column == "password_hash" -> password(value.toString())
            "$table.$column" in RANDOM -> length(value)
            // How often there was something to work out depends on how fast it was done.
            column == "marks" -> "<a number>"
            // How well a machine packs can differ.
            column == "bytes" && row["derived"] == true -> "<a number>"
            column.endsWith("_hash") -> disguise.hide(value.toString()).takeIf { it.startsWith("<") } ?: length(value)
            // On one line, and so that blanks at the ends can be seen.
            else -> disguise.hide(value.toString()).replace("\n", "\\n").replace(BLANK_AT_AN_END, "<blank>")
        }
    }

    private fun length(value: Any): String =
        "<${value.toString().length} characters>"

    private fun time(value: Long): String {
        val fromNow = (value - System.currentTimeMillis()) / 60_000.0
        val minutes = (fromNow / STEP).roundToLong() * STEP
        return when {
            abs(minutes) > A_YEAR -> value.toString()
            minutes == 0L && fromNow > 0 -> "<in a few minutes>"
            minutes == 0L -> "<now>"
            minutes % A_DAY == 0L -> "<now + ${minutes / A_DAY} days>"
            else -> "<now + $minutes minutes>"
        }
    }

    /** What a later version needs to check the password is written before the two random parts. */
    private fun password(value: String): String {
        val parts = value.split('$')
        val lengths = parts.takeLast(2).map { "<${it.length} characters>" }
        return (parts.dropLast(2) + lengths).joinToString("$")
    }

    private companion object {

        /** So many minutes, because filling the server takes a while. */
        const val STEP = 10
        const val A_DAY = 24 * 60
        const val A_YEAR = 366 * A_DAY

        val BLANK_AT_AN_END = Regex("^ | $")

        val TIMES = setOf(
            "added_at",
            "ask_at",
            "at",
            "began_at",
            "confirmed_at",
            "created_at",
            "done_at",
            "ended_at",
            "expires_at",
            "last_used_at",
            "received_at",
            "removed_at",
            "scanned_at",
            "signed_in_at",
            "until_at",
            "updated_at",
        )

        val RANDOM = setOf(
            "oidc_attempt.nonce",
            "oidc_attempt.verifier",
            "oidc_attempt.refresh_token",
            "server_state.epoch",
            "session.next_token_key",
            "session.refresh_token",
            "session.token_key",
        )
    }
}
