package dk.frankbille.kortopia.server.settings

/** A provider to sign in with, such as `KORTOPIA_OIDC_MAIN_ISSUER`. */
data class ProviderProperties(
    val name: String = "",
    val issuer: String = "",
    val clientId: String = "",
    val clientSecret: String = "",
    /** Who may use the app. Not set: no group decides. */
    val usersGroup: String = "",
    /** Who may use the backoffice. Not set: there is no backoffice. */
    val adminsGroup: String = "",
    val groupsScope: String = "",
    val groupsClaim: String = "",
) {

    val asksForGroups: Boolean
        get() = usersGroup.isNotBlank() || adminsGroup.isNotBlank()

    val groupsScopeOrDefault: String
        get() = groupsScope.ifBlank { "groups" }

    /** Has the same name as the scope, if nothing else is set. */
    val groupsClaimOrDefault: String
        get() = groupsClaim.ifBlank { groupsScopeOrDefault }
}
