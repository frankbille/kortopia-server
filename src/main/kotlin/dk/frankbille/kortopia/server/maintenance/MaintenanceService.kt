package dk.frankbille.kortopia.server.maintenance

import dk.frankbille.kortopia.server.administration.AdministrationService
import dk.frankbille.kortopia.server.administration.AdministratorActionType.FETCH_AGAIN
import dk.frankbille.kortopia.server.feed.CursorService
import dk.frankbille.kortopia.server.session.ActingAdministrator
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class MaintenanceService(
    private val administrationService: AdministrationService,
    private val cursorService: CursorService,
) {

    /** Every app gets everything again. Needed after a backup has been put back. */
    @Transactional
    fun expireCursors(administrator: ActingAdministrator) {
        administrationService.requireAdministrator(administrator)
        cursorService.expireCursors()
        administrationService.recordAction(administrator, FETCH_AGAIN)
    }
}
