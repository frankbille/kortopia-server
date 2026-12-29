package dk.frankbille.kortopia.server.db

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.ObjectMapper

@Component
class Database(val jdbc: JdbcTemplate, manager: PlatformTransactionManager, private val json: ObjectMapper) {
    private val transaction = TransactionTemplate(manager)

    /** All or nothing. */
    fun <T : Any> write(work: () -> T): T = transaction.execute { work() }

    /** `"id ${db.among}"` with [list] as its one argument, however long the list is. */
    val among = "= ANY (ARRAY(SELECT jsonb_array_elements_text(?::jsonb)))"

    /** For whole numbers. */
    val amongNumbers = "= ANY (ARRAY(SELECT jsonb_array_elements_text(?::jsonb)::integer))"

    /** Rows with an `id` and a `number`, which are given as one parameter: see [pairs]. */
    val paired = "SELECT value ->> 0 AS id, CAST(value ->> 1 AS INTEGER) AS number FROM jsonb_array_elements(CAST(? AS jsonb))"

    fun pairs(numbers: Map<String, Long>) = list(numbers.map { listOf(it.key, it.value) })

    fun list(values: Collection<Any>): String = json.writeValueAsString(values)
}
