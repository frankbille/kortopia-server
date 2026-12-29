package dk.frankbille.kortopia.server.session

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.user.IdentityRepository
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

/**
 * Where a provider's group decides who may use the app, being let in once isn't enough: the provider has to say so again
 * within `KORTOPIA_GROUP_DAYS`.
 *
 * - A session with a refresh token stands by itself: the provider is asked about it while it is in use, and its days
 *   begin again with each good answer.
 * - The others of the same user (from a provider that gives no such token, from a password, or from before) go by when
 *   the person last signed in there.
 *
 * It counts for everything a user who is known by such a provider does, however they signed in. Otherwise somebody could
 * set a password while they are in the group, and go on using it afterwards. Not for those a provider doesn't know, and
 * not for an administrator with a password, who is the way in when the provider is away. Without such a group there are
 * no rules here.
 */
@Service
class MembershipService(
    private val identityRepository: IdentityRepository,
    private val clock: Clock,
    properties: KortopiaProperties,
) {

    /** The providers with a group that decides. */
    val decidingIssuers: List<String> =
        properties.providers.values
            .filter { it.usersGroup.isNotBlank() }
            .map { it.issuer }
            .distinct()

    private val duration = Duration.ofDays(properties.groupDays).toMillis()

    /** Does a group at this provider decide? Then a user can't take it away from themselves. */
    fun isDecidedBy(issuer: String): Boolean = issuer in decidingIssuers

    /** A good answer from before this is too old. */
    fun findOldestGoodAnswer(): Long = clock.millis() - duration

    /** When the days after a good answer are over. */
    fun findEndAfter(confirmedAt: Long): Long = confirmedAt + duration

    /**
     * Until when the user may use the app if the provider says nothing more. Null: no group decides that.
     *
     * @param confirmedAt the last good answer for a session with a refresh token
     */
    fun findEnd(
        userId: String,
        confirmedAt: Long? = null,
    ): Long? = findLastSignIn(userId)?.let { findEndAfter(confirmedAt ?: it) }

    /**
     * May the user begin a session with a password, or with a provider that has no group? Not when the one that decides
     * gives refresh tokens: a session without one would go on for days after they were taken out, and nobody would have
     * asked.
     */
    fun allowsOtherWays(userId: String): Boolean {
        val end = findEnd(userId) ?: return true
        return end > clock.millis() &&
            !identityRepository.existsByUserIdAndHasRefreshTokenTrueAndIssuerIn(userId, decidingIssuers)
    }

    private fun findLastSignIn(userId: String): Long? =
        if (decidingIssuers.isEmpty()) {
            null
        } else {
            identityRepository.findLastConfirmation(userId, decidingIssuers)
        }
}
