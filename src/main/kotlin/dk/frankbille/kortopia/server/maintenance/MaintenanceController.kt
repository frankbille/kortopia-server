package dk.frankbille.kortopia.server.maintenance

import dk.frankbille.kortopia.server.session.SignedInUser
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/admin")
class MaintenanceController(
    private val maintenanceService: MaintenanceService,
) {

    @PostMapping("/expire-cursors")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun expireCursors(
        @AuthenticationPrincipal administrator: SignedInUser,
    ) = maintenanceService.expireCursors(administrator)
}
