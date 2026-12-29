package dk.frankbille.kortopia.server.users

import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

data class UserAnswer(
    val id: String, val username: String, val email: String?, val administrator: Boolean, val disabled: Boolean, val hasPassword: Boolean, val createdAt: Long,
)

data class UserList(val users: List<UserAnswer>)
data class NewUser(val username: String, val email: String?, val password: String?, val administrator: Boolean = false)
data class UserChange(val email: String?, val password: String?, val administrator: Boolean?, val disabled: Boolean?)
data class SyncKeyList(val keys: List<SyncKey>)
data class SyncKeyName(val name: String)

/** Only for administrators, see [Security]. An administrator can't see anybody's portfolio. What changes something is in [Administration]. */
@RestController
@RequestMapping("/api/v1/admin")
class AdministrationApi(private val users: Users, private val keys: SyncKeys, private val administration: Administration) {
    @GetMapping("/users")
    fun users() = UserList(users.all().map(::answer))

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    fun create(@RequestBody body: NewUser, @AuthenticationPrincipal me: SignedIn) =
        answer(administration.makeUser(me, body.username, body.email, body.password, body.administrator))

    @PatchMapping("/users/{user}")
    fun change(@PathVariable user: String, @RequestBody body: UserChange, @AuthenticationPrincipal me: SignedIn) =
        answer(administration.change(me, user, body.email, body.password, body.administrator, body.disabled))

    @DeleteMapping("/users/{user}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(@PathVariable user: String, @AuthenticationPrincipal me: SignedIn) = administration.delete(me, user)

    @DeleteMapping("/users/{user}/identities")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun forgetProviders(@PathVariable user: String, @AuthenticationPrincipal me: SignedIn) = administration.forgetProviders(me, user)

    @GetMapping("/sync-keys")
    fun keys() = SyncKeyList(keys.all())

    @PostMapping("/sync-keys")
    @ResponseStatus(HttpStatus.CREATED)
    fun createKey(@RequestBody body: SyncKeyName, @AuthenticationPrincipal me: SignedIn): NewSyncKey = administration.makeKey(me, body.name)!!

    @DeleteMapping("/sync-keys/{key}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteKey(@PathVariable key: String, @AuthenticationPrincipal me: SignedIn) = administration.withdrawKey(me, key)

    @PostMapping("/expire-cursors")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun expireCursors(@AuthenticationPrincipal me: SignedIn) = administration.fetchAgain(me)

    private fun answer(user: User) =
        UserAnswer(user.id, user.username, user.email, user.administrator, user.disabled, user.passwordHash != null, user.createdAt)
}
