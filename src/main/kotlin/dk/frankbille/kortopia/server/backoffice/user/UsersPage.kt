package dk.frankbille.kortopia.server.backoffice.user

import dk.frankbille.kortopia.server.backoffice.Paging

data class UsersPage(
    val people: List<PersonRow>,
    val paging: Paging,
    val outsiders: List<OutsiderRow>,
    val now: Long,
    val notice: String?,
)
