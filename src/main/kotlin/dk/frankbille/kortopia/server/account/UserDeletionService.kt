package dk.frankbille.kortopia.server.account

import dk.frankbille.kortopia.server.session.BackofficeSessionService
import dk.frankbille.kortopia.server.user.UserService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class UserDeletionService(
    private val userService: UserService,
    private val backofficeSessionService: BackofficeSessionService,
) {

    /** With everything that is theirs, at once and for good. */
    @Transactional
    fun deleteUser(userId: String) {
        userService.getUserWhoIsNotNeeded(userId)
        backofficeSessionService.endSessionsOfUser(userId)
        userService.deleteUser(userId)
    }
}
