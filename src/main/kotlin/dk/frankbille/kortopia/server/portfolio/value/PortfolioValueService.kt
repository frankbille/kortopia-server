package dk.frankbille.kortopia.server.portfolio.value

import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Service
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private const val SECONDS_TO_STOP = 10L

/** Has one thread that works out what [PortfolioValueMarkService] has marked. */
@Service
class PortfolioValueService(
    private val portfolioValueWorkRepository: PortfolioValueWorkRepository,
    private val portfolioValueCalculationService: PortfolioValueCalculationService,
) {

    private val worker =
        Executors.newSingleThreadExecutor(
            Thread
                .ofPlatform()
                .name("values")
                .daemon()
                .factory(),
        )
    private val isWaiting = AtomicBoolean()

    /** For what was left when the server stopped. */
    @EventListener(ApplicationReadyEvent::class)
    fun start() = wake()

    @PreDestroy
    fun stop() {
        worker.shutdown()
        worker.awaitTermination(SECONDS_TO_STOP, TimeUnit.SECONDS)
    }

    /** Call it when the transaction is over. Also once an hour, for what was left when something failed. */
    fun wake() {
        if (!worker.isShutdown && isWaiting.compareAndSet(false, true)) {
            worker.execute {
                isWaiting.set(false)
                calculateMarkedPortfolios()
            }
        }
    }

    private fun calculateMarkedPortfolios() {
        val failedUserIds = HashSet<String>()
        while (true) {
            val userIds =
                try {
                    portfolioValueWorkRepository
                        .findMarkedUserIds()
                        .filterNot { it in failedUserIds }
                } catch (exception: Exception) {
                    log.error("Couldn't see which portfolios to work out", exception)
                    return
                }
            if (userIds.isEmpty()) {
                return
            }
            for (userId in userIds) {
                if (worker.isShutdown) {
                    return
                }
                try {
                    portfolioValueCalculationService.calculate(userId)
                } catch (exception: Exception) {
                    failedUserIds += userId
                    log.error(
                        "The value of a portfolio couldn't be worked out. It is tried again within an hour",
                        exception,
                    )
                }
            }
        }
    }

    private companion object {

        val log = LoggerFactory.getLogger(PortfolioValueService::class.java)!!
    }
}
