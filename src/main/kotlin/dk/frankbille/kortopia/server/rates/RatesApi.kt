package dk.frankbille.kortopia.server.rates

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.catalog.alreadyHas
import dk.frankbille.kortopia.server.catalog.array
import dk.frankbille.kortopia.server.catalog.day
import dk.frankbille.kortopia.server.catalog.weakEtag
import dk.frankbille.kortopia.server.catalog.writeText
import dk.frankbille.kortopia.server.web.ApiException
import dk.frankbille.kortopia.server.web.invalid
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/rates")
class RatesApi(private val rates: Rates, settings: KortopiaProperties) {
    private val caching = if (settings.publicCatalog) "public, no-cache" else "private, no-cache"

    @GetMapping
    fun latest(request: HttpServletRequest, response: HttpServletResponse) {
        val latest = rates.latest() ?: throw ApiException(HttpStatus.NOT_FOUND, "no_rates", "This server has no exchange rates yet")
        if (alreadyHas(request, response, weakEtag(latest.day, latest.rates), caching)) return
        response.writeText { it.write("{\"day\":\"${latest.day}\",$ORIGIN,\"rates\":${latest.rates}}") }
    }

    @GetMapping("/history")
    fun history(@RequestParam from: String?, @RequestParam to: String?, request: HttpServletRequest, response: HttpServletResponse) {
        fun parse(text: String) = day(text) ?: throw invalid("A day is such as 2026-12-28")
        val first = from?.let(::parse)
        val last = to?.let(::parse)
        if (first != null && last != null && first > last) throw invalid("'from' is after 'to'")
        val days = rates.between(first, last).map { "{\"day\":\"${it.day}\",\"rates\":${it.rates}}" }
        if (alreadyHas(request, response, weakEtag(*days.toTypedArray()), caching)) return
        response.writeText { out ->
            out.write("{$ORIGIN,\"days\":")
            out.array(days)
            out.write("}")
        }
    }

    private companion object {
        const val ORIGIN = "\"base\":\"EUR\",\"source\":\"ecb\""
    }
}
