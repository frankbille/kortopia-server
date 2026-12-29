package dk.frankbille.kortopia.server.rate

import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.io.IOException
import java.time.Instant

private val log = LoggerFactory.getLogger(ExchangeRateFetcher::class.java)

/**
 * Gets the bank's file once, and saves what is believed of it.
 *
 * It is the file with the last 90 days, of 68 KB: so days when the server was off are filled in, and a day that was
 * corrected is seen.
 */
@Component
class ExchangeRateFetcher(
    private val bankClient: BankClient,
    private val exchangeRateService: ExchangeRateService,
) {

    /** Of the last file that was read, so that the same one isn't sent again. */
    private var lastModified: String? = null

    /**
     * Saves what is new, and says what there is to say if the day we wait for wasn't there.
     *
     * @param saved the last days we have, see [RateJudge.judge]
     */
    fun fetchAndSave(
        saved: List<DailyRates>,
        now: Instant,
    ): String {
        val answer = bankClient.requestFile(lastModified)
        if (answer.statusCode() == HttpStatus.NOT_MODIFIED.value()) return "There are no newer exchange rates yet"
        if (answer.statusCode() != HttpStatus.OK.value()) {
            throw IOException("the source answered ${answer.statusCode()}")
        }
        val file = BankFileReader.read(answer.body().inputStream())
        val judgement = RateJudge.judge(file, saved, BankCalendar.findDate(now))
        for (refusal in judgement.refusals) {
            log.warn("Exchange rates that weren't used: {}", refusal)
        }
        val newDays = judgement.newDays
        if (newDays.isNotEmpty()) {
            exchangeRateService.save(newDays)
            log.info("Exchange rates until {} saved, {} new or corrected days", newDays.last().day, newDays.size)
        }
        lastModified =
            answer
                .headers()
                .firstValue("Last-Modified")
                .orElse(null)
        return if (judgement.refusals.isEmpty()) {
            "There are no newer exchange rates yet"
        } else {
            "The newest exchange rates look wrong"
        }
    }
}
