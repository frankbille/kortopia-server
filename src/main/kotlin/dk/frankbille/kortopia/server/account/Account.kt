package dk.frankbille.kortopia.server.account

import dk.frankbille.kortopia.server.user.Identity
import dk.frankbille.kortopia.server.user.User

/** What a user may see about themselves. */
class Account(
    val user: User,
    val identities: List<Identity>,
)
