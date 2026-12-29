package dk.frankbille.kortopia.server.session

/**
 * An administrator who does something: with the key of their user, or in the backoffice, where they may have no user.
 */
sealed interface ActingAdministrator {

    val sessionId: String
}
