package dk.frankbille.kortopia.server.backoffice.user

/**
 * A user in the list. [isAdministratorOfTheApi] is said on the user here, and [isAdministratorOfTheBackoffice] by a
 * group at the provider, the last time they signed in to it.
 */
data class PersonRow(
    val id: String,
    val name: String,
    val isAdministratorOfTheApi: Boolean,
    val isAdministratorOfTheBackoffice: Boolean,
    val isDisabled: Boolean,
    val activeAt: Long?,
    val devices: Long,
) {

    val isAdministrator
        get() = isAdministratorOfTheApi || isAdministratorOfTheBackoffice
}
