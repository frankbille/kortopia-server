package dk.frankbille.kortopia.server.security

/** What somebody may do. Somebody can have more than one. */
object Authorities {

    const val USER = "USER"
    const val ADMINISTRATOR = "ADMINISTRATOR"
    const val SYNC = "SYNC"
    const val BACKOFFICE_ADMINISTRATOR = "BACKOFFICE_ADMINISTRATOR"
}
