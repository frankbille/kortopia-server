package dk.frankbille.kortopia.server.backoffice.scan

import dk.frankbille.kortopia.server.backoffice.Choice

/** What the scans can be split by. The names are in the address. */
enum class ScanSplit(
    val key: String?,
    val title: String,
) {

    RULE(null, "Rule"),
    LANGUAGE("language", "Language"),
    SET("set", "Set"),
    DEVICE("device", "Device"),
    ;

    companion object {

        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: RULE

        fun buildChoices(
            here: ScanSplit,
            buildAddress: (ScanSplit) -> String,
        ) = entries.map { Choice(it.title, buildAddress(it), it == here) }
    }
}
