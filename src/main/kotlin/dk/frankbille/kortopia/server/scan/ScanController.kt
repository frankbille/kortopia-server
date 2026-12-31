package dk.frankbille.kortopia.server.scan

import dk.frankbille.kortopia.server.session.SignedInUser
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

/** Only ever about the user who asks. */
@RestController
@RequestMapping("/api/v1/me/scans")
class ScanController(
    private val scanCollectionService: ScanCollectionService,
    private val scanIntakeService: ScanIntakeService,
) {

    @GetMapping
    fun getScans(
        @AuthenticationPrincipal me: SignedInUser,
    ): ScanCollectionResponse = ScanCollectionResponse(scanCollectionService.findMyScans(me.userId))

    @PostMapping
    fun sendScans(
        @RequestBody input: SentScansInput,
        @AuthenticationPrincipal me: SignedInUser,
    ): TakenScansResponse = TakenScansResponse(scanIntakeService.takeInScans(me.userId, input))

    @PostMapping("/replays")
    fun sendReplays(
        @RequestBody input: SentScanReplaysInput,
        @AuthenticationPrincipal me: SignedInUser,
    ): TakenScansResponse = TakenScansResponse(scanIntakeService.takeInReplays(me.userId, input))

    @DeleteMapping
    fun deleteScans(
        @AuthenticationPrincipal me: SignedInUser,
    ): ScanCollectionResponse = ScanCollectionResponse(scanCollectionService.deleteScans(me.userId))
}
