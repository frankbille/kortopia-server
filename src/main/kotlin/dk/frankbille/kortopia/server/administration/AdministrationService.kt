package dk.frankbille.kortopia.server.administration

import dk.frankbille.kortopia.server.administration.AdministratorAction.Companion.ORIGIN_API
import dk.frankbille.kortopia.server.administration.AdministratorAction.Companion.ORIGIN_BACKOFFICE
import dk.frankbille.kortopia.server.db.Cursors
import dk.frankbille.kortopia.server.exceptions.NotSignedInException
import dk.frankbille.kortopia.server.users.Acting
import dk.frankbille.kortopia.server.users.Administrator
import dk.frankbille.kortopia.server.users.BackofficeSessions
import dk.frankbille.kortopia.server.users.Sessions
import dk.frankbille.kortopia.server.users.SignedIn
import dk.frankbille.kortopia.server.users.Users
import dk.frankbille.kortopia.server.users.shownName
import dk.frankbille.kortopia.server.web.safeText
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation.MANDATORY
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

private const val LONGEST_ABOUT = 100

/**
 * What everything an administrator does has in common. Who may ask for it at all is said in `Security`.
 *
 * A service that changes something for an administrator calls [requireAdministrator] first and [recordAction] when it is
 * done, in one transaction: the change isn't there without the record of it.
 */
@Service
class AdministrationService(
    private val administratorActionRepository: AdministratorActionRepository,
    private val cursors: Cursors,
    private val sessions: Sessions,
    private val backofficeSessions: BackofficeSessions,
    private val users: Users,
    private val clock: Clock,
) {

    /**
     * One administrator at a time, and only while they still are one: somebody who was just turned off doesn't get to
     * finish turning off another. `Security` looked before the transaction, which may have waited for that very change.
     */
    @Transactional(propagation = MANDATORY)
    fun requireAdministrator(administrator: Acting) {
        cursors.oneAtATime()
        val isStillAdministrator =
            when (administrator) {
                is SignedIn -> sessions.isOfAdministrator(administrator.sessionId)
                is Administrator -> backofficeSessions.isThere(administrator.sessionId)
            }
        if (!isStillAdministrator) {
            throw NotSignedInException()
        }
    }

    /** Only after [requireAdministrator]: it makes sure that nobody else takes the same number. */
    @Transactional(propagation = MANDATORY)
    fun recordAction(
        administrator: Acting,
        type: AdministratorActionType,
        about: String? = null,
    ) {
        administratorActionRepository.save(
            AdministratorAction(
                number = administratorActionRepository.findHighestNumber() + 1,
                at = clock.millis(),
                who = nameOf(administrator),
                origin = if (administrator is Administrator) ORIGIN_BACKOFFICE else ORIGIN_API,
                typeName = type.name,
                about = about?.let { safeText(it, LONGEST_ABOUT) },
            ),
        )
    }

    fun countActions(): Long = administratorActionRepository.count()

    /** The newest first. */
    fun findActions(pageable: Pageable): List<AdministratorAction> =
        administratorActionRepository.findAllByOrderByNumberDesc(pageable)

    private fun nameOf(administrator: Acting): String =
        when (administrator) {
            is SignedIn -> {
                users
                    .byId(administrator.userId)
                    ?.username
                    .orEmpty()
            }

            is Administrator -> {
                shownName(administrator.name)
            }
        }
}
