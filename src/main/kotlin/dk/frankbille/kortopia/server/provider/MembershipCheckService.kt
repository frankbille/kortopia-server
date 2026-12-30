package dk.frankbille.kortopia.server.provider

import dk.frankbille.kortopia.server.key.Secret
import dk.frankbille.kortopia.server.session.BackofficeSessionService
import dk.frankbille.kortopia.server.session.OpenedToken
import dk.frankbille.kortopia.server.session.SessionTokenService
import dk.frankbille.kortopia.server.session.SignedInUser
import dk.frankbille.kortopia.server.user.IdentityService
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessException
import org.springframework.stereotype.Service
import org.springframework.transaction.TransactionException
import org.springframework.transaction.support.TransactionOperations
import java.time.Clock
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

private const val MOST_AT_ONCE = 50
private const val SECONDS_TO_STOP_IN = 8L
private val TIME_TO_INSIST = Duration.ofMinutes(3)

/**
 * Asks the provider now and then whether somebody who uses the app may still do so. Whoever uses it stays signed in, and
 * whoever is taken out of the group, or turned off at the provider, is out soon after.
 *
 * It happens beside the request that shows that the app is in use, which never waits for it. Only a clear no ends
 * anything. When the provider is away, the session goes on until its days are over, see
 * [dk.frankbille.kortopia.server.session.MembershipService].
 *
 * A token can be used once, and the answer has the next one. So only one asks at a time, and what comes back is saved
 * before anything else.
 */
@Service
class MembershipCheckService(
    private val providerClient: ProviderClient,
    private val providerGroupService: ProviderGroupService,
    private val sessionTokenService: SessionTokenService,
    private val backofficeSessionService: BackofficeSessionService,
    private val identityService: IdentityService,
    private val transaction: TransactionOperations,
    private val clock: Clock,
) {

    private val threads = Executors.newVirtualThreadPerTaskExecutor()
    private val room = Semaphore(MOST_AT_ONCE)
    private val busySessions = ConcurrentHashMap.newKeySet<String>()
    private val stopping = CountDownLatch(1)

    /**
     * Before each try. If an answer is lost on the way, the provider may have used the token up. Pocket ID takes it
     * again for one minute, so all tries are within that. Only another number in tests.
     */
    internal var pauses: List<Duration> = listOf(Duration.ZERO, Duration.ofSeconds(5), Duration.ofSeconds(20))

    /** True while something is being asked. For tests. */
    internal val isBusy: Boolean
        get() = busySessions.isNotEmpty()

    /**
     * Somebody uses the app, with this [key]. Costs nothing but a look at the time, unless there is something to ask.
     */
    fun checkIfDue(
        signedInUser: SignedInUser,
        key: String,
    ) {
        val sessionId = signedInUser.sessionId
        val askAt = signedInUser.askProviderAt
        if (askAt == null || askAt > clock.millis() || !busySessions.add(sessionId)) {
            return
        }
        // When there are too many already, or we are stopping, the next request tries again.
        val hasRoom = room.tryAcquire()
        val hasBegun = hasRoom && runBeside { checkAndMakeRoom(sessionId, key) }
        if (!hasBegun && busySessions.remove(sessionId) && hasRoom) {
            room.release()
        }
    }

    private fun checkAndMakeRoom(
        sessionId: String,
        key: String,
    ) = try {
        check(sessionId, key)
    } finally {
        if (busySessions.remove(sessionId)) {
            room.release()
        }
    }

    /** Does what ends the session it is asked for in. The provider is told afterwards. */
    fun <T : Any> endOwnSession(
        signedInUser: SignedInUser,
        key: String,
        endSession: () -> T,
    ): T {
        var openedToken: OpenedToken? = null
        val result =
            transaction.execute {
                openedToken = sessionTokenService.keepToken(signedInUser.sessionId, key)
                endSession()
            }
        openedToken?.let { giveBack(it.provider, it.token) }
        return result
    }

    /** A token that isn't needed. */
    fun giveBack(
        providerId: String,
        token: Secret,
    ) {
        runBeside { providerClient.revoke(providerId, token) }
    }

    private fun check(
        sessionId: String,
        key: String,
    ) {
        val token = sessionTokenService.takeToken(sessionId, key) ?: return
        when (val answer = askUntilAnswered(token)) {
            is RefreshAnswer.Unavailable -> sessionTokenService.askLater(token)
            is RefreshAnswer.Refused -> handleRefusal(token, answer)
            is RefreshAnswer.Answered -> handleAnswer(token, answer)
        }
    }

    private fun askUntilAnswered(token: OpenedToken): RefreshAnswer {
        for (pause in pauses) {
            // When the server is stopping: once more, and without waiting.
            val isLastTry = stopping.await(pause.toMillis(), TimeUnit.MILLISECONDS)
            val answer = providerClient.refresh(token.provider, token.issuer, token.subject, token.token)
            if (answer != RefreshAnswer.Unavailable || isLastTry) {
                return answer
            }
        }
        return RefreshAnswer.Unavailable
    }

    private fun handleAnswer(
        token: OpenedToken,
        answer: RefreshAnswer.Answered,
    ) {
        val isSaved =
            insist { sessionTokenService.saveAnswer(token, answer.nextToken, answer.isInUsersGroup == true) }
        if (answer.isInAdministratorsGroup == false) {
            backofficeSessionService.endSessionsOfPerson(token.issuer, token.subject)
        }
        if (answer.isInUsersGroup == false) {
            endEverywhere(token)
        }
        // Also when they signed out while we asked: then nobody else knows of the new one.
        if (!isSaved || answer.isInUsersGroup == false) {
            providerClient.revoke(token.provider, answer.nextToken ?: token.token)
        }
        answer.picture?.let { identityService.changePicture(token.issuer, token.subject, it.address) }
    }

    /**
     * The old token is used up, so without this the person would be out. The database can be busy with a big delivery,
     * or start again.
     */
    private fun insist(save: () -> Boolean): Boolean {
        val end = System.nanoTime() + TIME_TO_INSIST.toNanos()
        while (true) {
            try {
                return save()
            } catch (exception: DataAccessException) {
                waitOrGiveUp(end, exception)
            } catch (exception: TransactionException) {
                waitOrGiveUp(end, exception)
            }
        }
    }

    private fun waitOrGiveUp(
        end: Long,
        exception: RuntimeException,
    ) {
        if (System.nanoTime() > end || stopping.await(1, TimeUnit.SECONDS)) {
            throw exception
        }
    }

    private fun handleRefusal(
        token: OpenedToken,
        answer: RefreshAnswer.Refused,
    ) {
        log.info("{} said that somebody may not go on", token.provider)
        if (answer.isAboutPerson) {
            backofficeSessionService.endSessionsOfPerson(token.issuer, token.subject)
            endEverywhere(token)
        } else {
            transaction.executeWithoutResult { endWithDoubt(token) }
        }
    }

    /** It can be about the token, or about the person. */
    private fun endWithDoubt(token: OpenedToken) {
        if (!sessionTokenService.endSessionWithToken(token)) {
            // They have signed out while we asked, and that is why it says no.
            return
        }
        // What has no token of its own ends too, unless they have signed in there since the last good answer.
        identityService.takeBackConfirmation(token.identityId, token.confirmedAt)
        sessionTokenService.askSoonAboutOthers(token)
    }

    private fun endEverywhere(token: OpenedToken) {
        providerGroupService.refuse(token.issuer, token.subject)
        sessionTokenService.endSession(token)
    }

    private fun runBeside(work: () -> Unit): Boolean =
        try {
            threads.execute { runAndLogFailure(work) }
            true
        } catch (_: RejectedExecutionException) {
            false
        }

    private fun runAndLogFailure(work: () -> Unit) =
        try {
            work()
        } catch (exception: Exception) {
            log.warn("Asking a provider went wrong: {}", exception.javaClass.simpleName)
        }

    /** What has been asked gets its answer saved, before the database is closed. */
    @PreDestroy
    fun stop() {
        stopping.countDown()
        threads.shutdown()
        threads.awaitTermination(SECONDS_TO_STOP_IN, TimeUnit.SECONDS)
    }

    private companion object {

        val log = LoggerFactory.getLogger(MembershipCheckService::class.java)!!
    }
}
