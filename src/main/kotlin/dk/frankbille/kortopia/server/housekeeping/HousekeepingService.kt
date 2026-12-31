package dk.frankbille.kortopia.server.housekeeping

import dk.frankbille.kortopia.server.attemptlimit.AttemptLimitService
import dk.frankbille.kortopia.server.card.index.CardIndexService
import dk.frankbille.kortopia.server.delivery.DeliveryRecordService
import dk.frankbille.kortopia.server.portfolio.change.PortfolioChangeService
import dk.frankbille.kortopia.server.portfolio.value.PortfolioValueService
import dk.frankbille.kortopia.server.price.statistics.PriceDayService
import dk.frankbille.kortopia.server.provider.SignInAttemptService
import dk.frankbille.kortopia.server.scan.ScanCleaningService
import dk.frankbille.kortopia.server.session.BackofficeSessionService
import dk.frankbille.kortopia.server.session.SessionService
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service

/** Throws away what is no longer good for anything, and looks for work that was left. */
@Service
class HousekeepingService(
    private val sessionService: SessionService,
    private val backofficeSessionService: BackofficeSessionService,
    private val signInAttemptService: SignInAttemptService,
    private val attemptLimitService: AttemptLimitService,
    private val deliveryRecordService: DeliveryRecordService,
    private val portfolioChangeService: PortfolioChangeService,
    private val portfolioValueService: PortfolioValueService,
    private val cardIndexService: CardIndexService,
    private val priceDayService: PriceDayService,
    private val scanCleaningService: ScanCleaningService,
) {

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1H")
    fun run() {
        sessionService.deleteExpiredSessions()
        backofficeSessionService.deleteExpiredSessions()
        signInAttemptService.deleteExpiredAttempts()
        attemptLimitService.deleteExpired()
        deliveryRecordService.deleteOldRecords()
        portfolioChangeService.deleteOldChanges()
        portfolioValueService.wake()
        if (!cardIndexService.isReady) {
            cardIndexService.check()
        }
        priceDayService.check()
        scanCleaningService.wake()
    }
}
