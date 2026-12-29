package dk.frankbille.kortopia.server.web

import com.fasterxml.jackson.annotation.JsonRawValue
import com.fasterxml.jackson.annotation.JsonValue

/** JSON that is stored just as the app gets it, and becomes a part of an answer without being read. */
data class StoredJson(
    @get:JsonValue
    @get:JsonRawValue
    val json: String,
)
