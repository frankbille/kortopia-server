package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.users.Administration
import dk.frankbille.kortopia.server.users.Administrator
import dk.frankbille.kortopia.server.users.BACKOFFICE
import dk.frankbille.kortopia.server.users.SyncKey
import dk.frankbille.kortopia.server.users.SyncKeys
import dk.frankbille.kortopia.server.web.ApiException
import dk.frankbille.kortopia.server.web.invalid
import dk.frankbille.kortopia.server.web.notFound
import dk.frankbille.kortopia.server.web.remembered
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.stereotype.Controller
import org.springframework.ui.Model
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import java.time.Clock
import java.util.UUID

/** The keys of the programs that deliver. */
@Controller
@RequestMapping("$BACKOFFICE/keys")
class KeyPages(private val keys: SyncKeys, private val administration: Administration, private val clock: Clock) {
    @GetMapping
    fun list(@RequestParam done: String?, model: Model): String {
        model.addAttribute("keys", keys.all().map(::shown))
        model.addAttribute("now", clock.millis())
        // The id of the next key: a page that is sent twice, as when it is loaded again, makes one key.
        model.addAttribute("next", UUID.randomUUID().toString())
        model.addAttribute("done", Said.of(done))
        return "backoffice/keys"
    }

    /** Answers with the key itself, so it is in no address and is stored nowhere. The browser may not keep the page either: see CacheRules. */
    @PostMapping
    fun make(@RequestParam name: String, @RequestParam next: String, @AuthenticationPrincipal me: Administrator, model: Model): String {
        val id = runCatching { UUID.fromString(next).toString() }.getOrNull() ?: throw invalid("Open the page with the keys again and try once more")
        val new = administration.makeKey(me, name.trim(), id)
            ?: throw ApiException(HttpStatus.CONFLICT, "taken", "This key has been made already, and is only shown once. If you don't have it, withdraw it and make another")
        model.addAttribute("name", remembered(new.name, 100))
        model.addAttribute("key", new.key)
        return "backoffice/key-made"
    }

    @GetMapping("/{id}/withdraw")
    fun askToWithdraw(@PathVariable id: String, model: Model): String {
        model.addAttribute("key", shown(keys.byId(id) ?: throw notFound("There is no such key")))
        model.addAttribute("now", clock.millis())
        return "backoffice/key-withdraw"
    }

    @PostMapping("/{id}/withdraw")
    fun withdraw(@PathVariable id: String, @AuthenticationPrincipal me: Administrator): ResponseEntity<Unit> {
        administration.withdrawKey(me, id)
        return Said.WITHDRAWN.at(To.KEYS)
    }

    private fun shown(key: SyncKey) = key.copy(name = remembered(key.name, 100).ifEmpty { "(no name)" })
}
