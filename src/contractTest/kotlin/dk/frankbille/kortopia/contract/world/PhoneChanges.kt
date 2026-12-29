package dk.frankbille.kortopia.contract.world

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client

/** The changes a phone sends about its portfolio. The ids are fixed, so the answers are the same each time. */
object PhoneChanges {

    const val JUNE_FIRST = 1717200000000
    const val JUNE_TENTH_AT_NOON = 1718020800000

    /** In Central Europe it is half past midnight on the 11th. */
    const val JUNE_TENTH_LATE_IN_THE_EVENING = 1718058600000
    const val JUNE_ELEVENTH_AT_NOON = 1718107200000
    const val JUNE_TWELFTH_AT_NOON = 1718193600000
    const val JUNE_TWENTIETH_AT_NOON = 1718884800000

    fun copyId(number: Int): String =
        "00000000-0000-1000-8000-" + number.toString().padStart(12, '0')

    fun changeId(number: Int): String =
        "00000000-0000-1000-9000-" + number.toString().padStart(12, '0')

    /** The app's own copy of what identifies a card, with only what it must have. */
    fun card(number: String = "001"): Map<String, Any> =
        mapOf(
            "id" to "en/moss1-$number",
            "name" to "Pebblit",
            "number" to number,
            "setID" to "moss1",
            "setName" to "Moss Hollow",
            "versions" to listOf("normal", "reverse"),
        )

    fun add(
        change: Int,
        copy: Int,
        card: String = "001",
        version: String = "normal",
        at: Long = JUNE_FIRST,
    ): Map<String, Any> =
        mapOf(
            "id" to changeId(change),
            "type" to "add",
            "copy" to copyId(copy),
            "card" to card(card),
            "version" to version,
            "at" to at,
        )

    fun change(
        change: Int,
        copy: Int,
        vararg fields: Pair<String, Any>,
    ): Map<String, Any> =
        mapOf("id" to changeId(change), "type" to "change", "copy" to copyId(copy)) + fields

    fun remove(
        change: Int,
        copy: Int,
        at: Long = JUNE_TWELFTH_AT_NOON,
    ): Map<String, Any> =
        mapOf("id" to changeId(change), "type" to "remove", "copy" to copyId(copy), "at" to at)

    fun restore(
        change: Int,
        copy: Int,
    ): Map<String, Any> =
        mapOf("id" to changeId(change), "type" to "restore", "copy" to copyId(copy))

    fun sync(
        phone: Client,
        vararg changes: Any,
    ): Answer =
        phone.post("/portfolio/sync", mapOf("changes" to changes.toList()))

    fun syncFrom(
        phone: Client,
        cursor: String,
        vararg changes: Any,
    ): Answer =
        phone.post("/portfolio/sync", mapOf("cursor" to cursor, "changes" to changes.toList()))
}
