package dk.frankbille.kortopia.server.rate

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/** The waiting time doubles with each try: 1, 2, 4, 8 and then this many times, which the limit below cuts to 12 hours. */
private const val MOST_DOUBLINGS = 4
private const val LONGEST_WAIT_IN_HOURS = 12L

/** Judging a day needs the one before it, so the newest day we have needs one more. */
private const val DAYS_TO_COMPARE_WITH = 2

private val log = LoggerFactory.getLogger(ExchangeRateScheduler::class.java)

/**
 * Says when to get the European Central Bank's exchange rates, usually with one request on each working day.
 *
 * It only asks when a new day should be there, and then waits longer and longer if it isn't.
 */
@Component
class ExchangeRateScheduler(
    private val properties: KortopiaProperties,
    private val exchangeRateService: ExchangeRateService,
    private val exchangeRateFetcher: ExchangeRateFetcher,
    private val clock: Clock,
) {

    private var awaitedDay: LocalDate? = null
    private var tries = 0
    private var nextTry = Instant.MIN

    /** Looks at the clock. It is only now and then that something is fetched. */
    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT10M")
    fun fetchWhenExpected() {
        if (!properties.exchangeRates) return
        val now = clock.instant()
        val published = BankCalendar.findNewestPublishedDay(now)
        val saved = exchangeRateService.findLast(DAYS_TO_COMPARE_WITH)
        val newest = saved.lastOrNull()?.day
        if (newest != null && newest >= published) return
        if (published != awaitedDay) {
            awaitedDay = published
            tries = 0
            nextTry = now
        }
        if (now < nextTry) return
        val wait = Duration.ofHours(minOf(1L shl minOf(tries++, MOST_DOUBLINGS), LONGEST_WAIT_IN_HOURS))
        nextTry = now + wait
        val outcome = tryToFetch(saved, now)
        val latest = exchangeRateService.findLatest()?.date
        if (latest != null && latest >= published) return
        log.warn(
            "{}. {}. Trying again in {} h",
            outcome,
            latest?.let { "The last ones are from $it" } ?: "There are none yet",
            wait.toHours(),
        )
    }

    /** What there is to say if the day we wait for wasn't there. */
    private fun tryToFetch(
        saved: List<DailyRates>,
        now: Instant,
    ): String =
        try {
            exchangeRateFetcher.fetchAndSave(saved, now)
        } catch (e: StrangeRatesException) {
            "The file with exchange rates wasn't used: ${e.message}"
        } catch (e: IOException) {
            "The exchange rates couldn't be fetched: ${e.message ?: e.javaClass.simpleName}"
        }
}
