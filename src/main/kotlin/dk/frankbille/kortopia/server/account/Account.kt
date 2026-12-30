package dk.frankbille.kortopia.server.account

import dk.frankbille.kortopia.server.user.Identity
import dk.frankbille.kortopia.server.user.User

/** What a user may see about themselves. */
class Account(
    val user: User,
    val identities: List<Identity>,
) {

    /** With several providers, that of the one that was added first and has any. */
    val picture: String?
        get() = identities.firstNotNullOfOrNull { it.picture }
}
