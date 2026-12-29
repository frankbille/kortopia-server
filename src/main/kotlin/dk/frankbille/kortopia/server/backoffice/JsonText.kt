package dk.frankbille.kortopia.server.backoffice

import tools.jackson.databind.JsonNode

/** A field of a stored set or card. What isn't text is as if it wasn't there. */
fun JsonNode.findText(field: String): String? = get(field)?.takeIf { it.isString }?.asString()

fun JsonNode.findOtherNames(): List<OtherName> =
    get("names")
        ?.properties()
        .orEmpty()
        .map { (language, name) -> OtherName(Format.language(language), name.asString()) }
