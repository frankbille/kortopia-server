package dk.frankbille.kortopia.server.fingerprint

import dk.frankbille.kortopia.server.card.ChangesQuestion
import dk.frankbille.kortopia.server.feed.FeedName
import dk.frankbille.kortopia.server.web.PackedJsonWriter
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

/** Each card takes 3 KB and an answer is whole in memory, so there are fewer in one than of cards and prices. */
private const val ORDINARY_LIMIT = 500
private const val HIGHEST_LIMIT = 1000

@RestController
@RequestMapping("/api/v1")
class FingerprintController(
    private val fingerprintService: FingerprintService,
    private val packedJsonWriter: PackedJsonWriter,
) {

    @GetMapping("/changes/fingerprints")
    fun getChanges(
        @RequestParam method: String,
        @RequestParam cursor: String?,
        @RequestParam language: List<String>?,
        @RequestParam limit: Int?,
        request: HttpServletRequest,
        response: HttpServletResponse,
    ) {
        val fingerprintMethod = FingerprintMethod.get(method)
        val question =
            ChangesQuestion.of(
                feedName = FeedName.FINGERPRINTS,
                cursor = cursor,
                languages = language,
                limit = limit ?: ORDINARY_LIMIT,
                highestLimit = HIGHEST_LIMIT,
                part = fingerprintMethod.id,
            )
        val changes = fingerprintService.findChanges(fingerprintMethod, question)
        packedJsonWriter.write(request, response, FingerprintChangesResponse(changes))
    }
}
