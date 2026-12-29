package dk.frankbille.kortopia.server.backoffice.synckey

import dk.frankbille.kortopia.server.backoffice.Notice
import dk.frankbille.kortopia.server.backoffice.PageAddresses
import dk.frankbille.kortopia.server.exceptions.InvalidInputException
import dk.frankbille.kortopia.server.session.BACKOFFICE
import dk.frankbille.kortopia.server.session.BackofficeAdministrator
import dk.frankbille.kortopia.server.synckey.CreateSyncKeyInput
import dk.frankbille.kortopia.server.synckey.SyncKeyService
import dk.frankbille.kortopia.server.web.safeText
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.stereotype.Controller
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.servlet.ModelAndView
import java.time.Clock
import java.util.UUID

private const val LONGEST_NAME = 100

/** The keys of the programs that deliver. */
@Controller
@RequestMapping("$BACKOFFICE/keys")
class SyncKeyPageController(
    private val syncKeyService: SyncKeyService,
    private val clock: Clock,
) {

    @GetMapping
    fun showSyncKeys(
        @RequestParam done: String?,
    ): ModelAndView {
        val page =
            SyncKeysPage(
                syncKeys =
                    syncKeyService
                        .findSyncKeys()
                        .map(::SyncKeyRow),
                nextSyncKeyId = UUID.randomUUID().toString(),
                notice = Notice.findText(done),
                now = clock.millis(),
            )
        return ModelAndView("backoffice/keys", "page", page)
    }

    /**
     * Answers with the key itself, so it is in no address and is stored nowhere. The browser may not keep the page
     * either: see `NoStoreFilter`.
     */
    @PostMapping
    fun createSyncKey(
        @RequestParam name: String,
        @RequestParam next: String,
        @AuthenticationPrincipal administrator: BackofficeAdministrator,
    ): ModelAndView {
        val createdSyncKey =
            syncKeyService.createSyncKey(
                administrator = administrator,
                input = CreateSyncKeyInput(name.trim()),
                syncKeyId = parseSyncKeyId(next),
            )
        val page =
            CreatedSyncKeyPage(
                name = safeText(createdSyncKey.name, LONGEST_NAME),
                key = createdSyncKey.key,
            )
        return ModelAndView("backoffice/key-made", "page", page)
    }

    @GetMapping("/{syncKeyId}/withdraw")
    fun askToWithdrawSyncKey(
        @PathVariable syncKeyId: String,
    ): ModelAndView {
        val page =
            WithdrawSyncKeyPage(
                syncKey = SyncKeyRow(syncKeyService.getSyncKey(syncKeyId)),
                now = clock.millis(),
            )
        return ModelAndView("backoffice/key-withdraw", "page", page)
    }

    @PostMapping("/{syncKeyId}/withdraw")
    fun withdrawSyncKey(
        @PathVariable syncKeyId: String,
        @AuthenticationPrincipal administrator: BackofficeAdministrator,
    ): ResponseEntity<Unit> {
        syncKeyService.withdrawSyncKey(administrator, syncKeyId)
        return Notice.WITHDRAWN.redirectTo(PageAddresses.KEYS)
    }

    private fun parseSyncKeyId(text: String): String =
        runCatching { UUID.fromString(text).toString() }
            .getOrElse { throw InvalidInputException("Open the page with the keys again and try once more") }
}
