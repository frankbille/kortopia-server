package dk.frankbille.kortopia.contract.document

import dk.frankbille.kortopia.contract.access.AccessTable
import dk.frankbille.kortopia.contract.kept.KeptExchange
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledIfSystemProperty

/**
 * Everything that `api/openapi.yaml` says can come has a kept answer, so nothing in it can change without a test that
 * fails.
 */
@DisabledIfSystemProperty(named = "contract.write", matches = "true", disabledReason = "The files are being written")
class ContractCoverageTest {

    private val kept = KeptExchange.all()

    @Test
    fun `every operation has a kept answer for each time it goes well`() {
        val missing = ContractDocument.operations.flatMap { operation ->
            (operation.statuses.filter { it < 400 } - answers(operation)).map { "$operation: $it" }
        }

        assertThat(missing).isEmpty()
    }

    /** Who isn't let in is in the tables of who may do what, for every operation. */
    @Test
    fun `every operation has a kept answer for each way it can refuse`() {
        val tables = listOf("access", "access-public-catalog").map(AccessTable::statuses)
        val missing = ContractDocument.operations.flatMap { operation ->
            val cells = tables.flatMap { it["${operation.method} /api/v1${operation.path}"].orEmpty() }
            (operation.statuses - answers(operation) - cells.toSet()).map { "$operation: $it" }
        }

        assertThat(missing - NOT_KEPT.keys).isEmpty()
        assertThat(NOT_KEPT.keys - missing.toSet()).describedAs("kept after all").isEmpty()
    }

    @Test
    fun `every code has a kept answer with its status`() {
        val missing = CODES.filterNot { (code, status) -> kept.any { it.status == status && code in it.codes } }

        assertThat(missing).isEmpty()
    }

    @Test
    fun `there are no other codes, neither in the answers nor in the contract`() {
        val known = CODES.map { it.first }.toSet()

        assertThat(kept.flatMap { it.codes }.toSet() - known).isEmpty()
        assertThat(ContractDocument.wordsInCodeStyle.filter { '_' in it } - known).isEmpty()
    }

    /** The statuses in the kept answers to this operation. */
    private fun answers(operation: Operation): Set<Int> =
        kept.filter { ContractDocument.operationOf(it.request) == operation }
            .map { it.status }
            .toSet()

    private companion object {

        /** What the contract says can come, and no test makes come, with the reason. */
        val NOT_KEPT = mapOf<String, String>()

        /** Each code with the status it comes with. Those of single lines in a delivery come with 200. */
        val CODES = listOf(
            "bad_code" to 400,
            "bad_password" to 400,
            "invalid" to 400,
            "too_many" to 400,
            "not_signed_in" to 401,
            "wrong_login" to 401,
            "no_user" to 403,
            "not_allowed" to 403,
            "not_in_group" to 403,
            "scans_off" to 403,
            "sign_in_again" to 403,
            "sign_up_off" to 403,
            "use_provider" to 403,
            "wrong_password" to 403,
            "no_rates" to 404,
            "not_found" to 404,
            "method_not_allowed" to 405,
            "last_administrator" to 409,
            "last_way_in" to 409,
            "provider_decides" to 409,
            "scans_deleted" to 409,
            "taken" to 409,
            "yourself" to 409,
            "cursor_expired" to 410,
            "too_large" to 413,
            "invalid" to 415,
            "strict" to 422,
            "too_many_refused" to 422,
            "too_many_removals" to 422,
            "too_many_attempts" to 429,
            "failed" to 500,
            "provider_unavailable" to 502,
            "unavailable" to 503,
            "duplicate" to 200,
            "invalid" to 200,
            "not_an_image" to 200,
            "set_has_cards" to 200,
            "too_long" to 200,
            "too_many" to 200,
            "too_old" to 200,
            "unknown_card" to 200,
            "unknown_copy" to 200,
            "unknown_scan" to 200,
            "unknown_set" to 200,
        )
    }
}
