package dk.frankbille.kortopia.server.provider

import dk.frankbille.kortopia.server.session.ProviderPerson

/** What a provider said about somebody. */
class ProviderStatement(
    val person: ProviderPerson,
    /** Null when they weren't asked for, or when the provider said nothing about them. */
    val groups: Set<String>?,
)
