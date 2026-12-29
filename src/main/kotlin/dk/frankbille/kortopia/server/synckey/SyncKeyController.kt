package dk.frankbille.kortopia.server.synckey

import dk.frankbille.kortopia.server.session.SignedInUser
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/admin/sync-keys")
class SyncKeyController(
    private val syncKeyService: SyncKeyService,
) {

    @GetMapping
    fun getSyncKeys(): SyncKeysResponse =
        SyncKeysResponse(
            syncKeyService
                .findSyncKeys()
                .map(::SyncKeyResponse),
        )

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    fun createSyncKey(
        @RequestBody input: CreateSyncKeyInput,
        @AuthenticationPrincipal administrator: SignedInUser,
    ): CreatedSyncKeyResponse = CreatedSyncKeyResponse(syncKeyService.createSyncKey(administrator, input))

    @DeleteMapping("/{key}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun withdrawSyncKey(
        @PathVariable("key") syncKeyId: String,
        @AuthenticationPrincipal administrator: SignedInUser,
    ) = syncKeyService.withdrawSyncKey(administrator, syncKeyId)
}
