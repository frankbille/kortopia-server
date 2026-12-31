package dk.frankbille.kortopia.server.administration

import dk.frankbille.kortopia.server.administration.AdministratorAction.Companion.ORIGIN_API
import dk.frankbille.kortopia.server.administration.AdministratorAction.Companion.ORIGIN_BACKOFFICE
import dk.frankbille.kortopia.server.exceptions.NotSignedInException
import dk.frankbille.kortopia.server.serverstate.ServerStateService
import dk.frankbille.kortopia.server.session.ActingAdministrator
import dk.frankbille.kortopia.server.session.BackofficeAdministrator
import dk.frankbille.kortopia.server.session.BackofficeSessionService
import dk.frankbille.kortopia.server.session.SessionService
import dk.frankbille.kortopia.server.session.SignedInUser
import dk.frankbille.kortopia.server.user.UserService
import dk.frankbille.kortopia.server.web.safeText
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation.MANDATORY
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

private const val LONGEST_ABOUT = 100

/**
 * What everything an administrator does has in common. Who may ask for it at all is said in
 * `SecurityConfiguration`.
 *
 * A service that changes something for an administrator calls [requireAdministrator] first and [recordAction] when it is
 * done, in one transaction: the change isn't there without the record of it.
 */
@Service
class AdministrationService(
    private val administratorActionRepository: AdministratorActionRepository,
    private val serverStateService: ServerStateService,
    private val sessionService: SessionService,
    private val backofficeSessionService: BackofficeSessionService,
    private val userService: UserService,
    private val clock: Clock,
) {

    /**
     * One administrator at a time, and only while they still are one: somebody who was just turned off doesn't get to
     * finish turning off another. The key was looked at before the transaction, which may have waited for that very
     * change.
     */
    @Transactional(propagation = MANDATORY)
    fun requireAdministrator(administrator: ActingAdministrator) {
        serverStateService.waitForTurn()
        val isStillAdministrator =
            when (administrator) {
                is SignedInUser -> sessionService.isOfAdministrator(administrator.sessionId)
                is BackofficeAdministrator -> backofficeSessionService.exists(administrator.sessionId)
            }
        if (!isStillAdministrator) {
            throw NotSignedInException()
        }
    }

    /** Only after [requireAdministrator]: it makes sure that nobody else takes the same number. */
    @Transactional(propagation = MANDATORY)
    fun recordAction(
        administrator: ActingAdministrator,
        type: AdministratorActionType,
        about: String? = null,
    ) {
        administratorActionRepository.save(
            AdministratorAction(
                number = administratorActionRepository.findHighestNumber() + 1,
                at = clock.millis(),
                who = nameOf(administrator),
                origin = if (administrator is BackofficeAdministrator) ORIGIN_BACKOFFICE else ORIGIN_API,
                typeName = type.name,
                about = about?.let { safeText(it, LONGEST_ABOUT) },
            ),
        )
    }

    /** The name shown for what the administrator did, also beside a correction of a card. */
    fun publicNameOf(administrator: ActingAdministrator): String = nameOf(administrator)

    fun countActions(): Long = administratorActionRepository.count()

    /** The newest first. */
    fun findActions(pageable: Pageable): List<AdministratorAction> =
        administratorActionRepository.findAllByOrderByNumberDesc(pageable)

    private fun nameOf(administrator: ActingAdministrator): String =
        when (administrator) {
            is SignedInUser -> {
                userService
                    .findUser(administrator.userId)
                    ?.username
                    .orEmpty()
            }

            is BackofficeAdministrator -> {
                BackofficeSessionService.publicNameOf(administrator.name)
            }
        }
}
