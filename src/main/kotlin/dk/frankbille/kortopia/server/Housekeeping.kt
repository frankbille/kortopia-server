package dk.frankbille.kortopia.server

import dk.frankbille.kortopia.server.catalog.CardIndex
import dk.frankbille.kortopia.server.catalog.DeliveryLog
import dk.frankbille.kortopia.server.catalog.prices.PriceDays
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.portfolio.Values
import dk.frankbille.kortopia.server.users.Attempts
import dk.frankbille.kortopia.server.users.BackofficeSessions
import dk.frankbille.kortopia.server.users.Providers
import dk.frankbille.kortopia.server.users.Sessions
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration

/** Throws away what is no longer good for anything, and looks for work that was left. */
@Component
class Housekeeping(
    private val sessions: Sessions, private val providers: Providers, private val attempts: Attempts, private val values: Values, private val db: Database,
    private val clock: Clock, private val backoffice: BackofficeSessions, private val index: CardIndex, private val priceDays: PriceDays,
    private val deliveries: DeliveryLog,
) {
    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1H")
    fun run() {
        sessions.forgetExpired()
        backoffice.forgetExpired()
        providers.forgetExpired()
        attempts.forgetOld()
        deliveries.forgetOld()
        // A change that is sent again after this long can still not double a card: the copy's own id is known.
        db.jdbc.update("DELETE FROM portfolio_change WHERE received_at < ?", clock.millis() - Duration.ofDays(400).toMillis())
        values.wake()
        if (!index.isReady) index.check()
        priceDays.check()
    }
}
