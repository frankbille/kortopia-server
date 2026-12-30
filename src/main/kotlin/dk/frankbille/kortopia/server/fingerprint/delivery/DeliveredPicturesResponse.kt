package dk.frankbille.kortopia.server.fingerprint.delivery

import com.fasterxml.jackson.annotation.JsonRawValue

/** A line in the list of fingerprints that the server has: which pictures those of a card were made from. */
class DeliveredPicturesResponse(
    val card: String,
    /** Is JSON already. */
    @get:JsonRawValue
    val pictures: String,
)
