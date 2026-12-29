package dk.frankbille.kortopia.server.provider

/** The database can't save all of the others. */
internal fun String.withoutControlCharacters(): String = filterNot { it.isISOControl() }
