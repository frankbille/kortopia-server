package dk.frankbille.kortopia.server

import dk.frankbille.kortopia.server.cardindex.CardIndexService
import dk.frankbille.kortopia.server.delivery.DeliveryRecordService
import dk.frankbille.kortopia.server.pricestatistics.PriceDayService
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.attemptlimit.AttemptLimitService
import dk.frankbille.kortopia.server.provider.SignInAttemptService
import dk.frankbille.kortopia.server.session.BackofficeSessionService
import dk.frankbille.kortopia.server.session.SessionService
import dk.frankbille.kortopia.server.portfolio.Values
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration

/** Throws away what is no longer good for anything, and looks for work that was left. */
@Component
class Housekeeping(
    private val sessions: SessionService, private val providers: SignInAttemptService, private val attempts: AttemptLimitService, private val values: Values, private val db: Database,
    private val clock: Clock, private val backoffice: BackofficeSessionService, private val index: CardIndexService, private val priceDays: PriceDayService,
    private val deliveries: DeliveryRecordService,
) {
    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1H")
    fun run() {
        sessions.deleteExpiredSessions()
        backoffice.deleteExpiredSessions()
        providers.deleteExpiredAttempts()
        attempts.deleteExpired()
        deliveries.deleteOldRecords()
        // A change that is sent again after this long can still not double a card: the copy's own id is known.
        db.jdbc.update("DELETE FROM portfolio_change WHERE received_at < ?", clock.millis() - Duration.ofDays(400).toMillis())
        values.wake()
        if (!index.isReady) index.check()
        priceDays.check()
    }
}
