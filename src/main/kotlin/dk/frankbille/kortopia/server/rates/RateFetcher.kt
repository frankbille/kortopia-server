package dk.frankbille.kortopia.server.rates

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpResponse.BodyHandlers
import java.time.Clock
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Gets the European Central Bank's exchange rates, usually with one request on each working day.
 *
 * It asks for the file with the last 90 days, of 68 KB: so days when the server was off are filled in, and a day that was corrected is seen. It only asks
 * when a new day should be there, and then waits longer and longer if it isn't. Nothing is sent but the request itself.
 */
@Component
class RateFetcher(private val settings: KortopiaProperties, private val rates: Rates, private val clock: Clock) {
    private val source = URI(settings.exchangeRatesUrl.ifBlank { "https://www.ecb.europa.eu/stats/eurofxref/eurofxref-hist-90d.xml" })
    private var awaited: LocalDate? = null
    private var tries = 0
    private var next = Instant.MIN

    /** Of the last file that was read, so that the same one isn't sent again. */
    private var lastModified: String? = null

    /** Looks at the clock. It is only now and then that something is fetched. */
    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT10M")
    fun run() {
        if (!settings.exchangeRates) return
        val now = clock.instant()
        val published = newestPublished(now)
        val saved = rates.last(2)
        val newest = saved.lastOrNull()?.day
        if (newest != null && newest >= published) return
        if (published != awaited) {
            awaited = published
            tries = 0
            next = now
        }
        if (now < next) return
        val wait = Duration.ofHours(minOf(1L shl minOf(tries++, 4), 12))
        next = now + wait
        val outcome = try {
            fetch(saved, now)
        } catch (e: StrangeRates) {
            "The file with exchange rates wasn't used: ${e.message}"
        } catch (e: IOException) {
            "The exchange rates couldn't be fetched: ${e.message ?: e.javaClass.simpleName}"
        }
        val latest = rates.latest()?.day
        if (latest != null && latest >= published) return
        log.warn("{}. {}. Trying again in {} h", outcome, latest?.let { "The last ones are from $it" } ?: "There are none yet", wait.toHours())
    }

    /** Saves what is new, and says what there is to say if the day we wait for wasn't there. */
    private fun fetch(saved: List<RateDay>, now: Instant): String {
        val request = HttpRequest.newBuilder(source).header("Accept", "application/xml, text/xml")
        lastModified?.let { request.header("If-Modified-Since", it) }
        val answer = ask(request.build())
        if (answer.statusCode() == 304) return "There are no newer exchange rates yet"
        if (answer.statusCode() != 200) throw IOException("the source answered ${answer.statusCode()}")
        val (new, refused) = judge(RateFile.read(answer.body().inputStream()), saved, now.atZone(FRANKFURT).toLocalDate())
        for (why in refused) log.warn("Exchange rates that weren't used: {}", why)
        if (new.isNotEmpty()) {
            rates.save(new)
            log.info("Exchange rates until {} saved, {} new or corrected days", new.last().day, new.size)
        }
        lastModified = answer.headers().firstValue("Last-Modified").orElse(null)
        return if (refused.isEmpty()) "There are no newer exchange rates yet" else "The newest exchange rates look wrong"
    }

    private fun ask(request: HttpRequest): HttpResponse<ByteArray> {
        // For one request a day there is no reason to keep it. It follows no redirects.
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
        try {
            // The time is for all of it, also a file that comes one byte at a time.
            return client.sendAsync(request, BodyHandlers.limiting(BodyHandlers.ofByteArray(), LARGEST)).get(30, TimeUnit.SECONDS)
        } catch (e: ExecutionException) {
            throw e.cause as? IOException ?: IOException(e.cause)
        } catch (_: TimeoutException) {
            throw IOException("no whole answer within 30 seconds")
        } finally {
            client.shutdownNow()
        }
    }

    companion object {
        private val log = LoggerFactory.getLogger(RateFetcher::class.java)!!
        private val FRANKFURT = ZoneId.of("Europe/Berlin")
        private const val LARGEST = 2L * 1024 * 1024

        /** The bank says "around 16:00". */
        private val PUBLISHED = LocalTime.of(16, 15)

        /** The newest day that should have rates by now. */
        fun newestPublished(now: Instant): LocalDate {
            val there = now.atZone(FRANKFURT)
            val last = there.toLocalDate().minusDays(if (there.toLocalTime() < PUBLISHED) 1 else 0)
            return generateSequence(last) { it.minusDays(1) }.first(::isPublishedOn)
        }

        /** Every working day but the six when the banks' payment system (T2) is closed. */
        private fun isPublishedOn(day: LocalDate): Boolean {
            if (day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY) return false
            if (day.monthValue to day.dayOfMonth in setOf(1 to 1, 5 to 1, 12 to 25, 12 to 26)) return false
            val easter = easter(day.year)
            return day != easter.minusDays(2) && day != easter.plusDays(1)
        }

        /** Easter Sunday, by the usual rule for the Gregorian calendar (Meeus, Jones and Butcher). */
        private fun easter(year: Int): LocalDate {
            val a = year % 19
            val b = year / 100
            val c = year % 100
            val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
            val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
            val m = (a + 11 * h + 22 * l) / 451
            val sum = h + l - 7 * m + 114
            return LocalDate.of(year, sum / 31, sum % 31 + 1)
        }
    }
}
