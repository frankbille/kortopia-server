package dk.frankbille.kortopia.server.backoffice

import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.db.Database
import dk.frankbille.kortopia.server.portfolio.Values
import dk.frankbille.kortopia.server.session.BackofficeSessionService
import dk.frankbille.kortopia.server.session.SessionService
import dk.frankbille.kortopia.server.user.User
import dk.frankbille.kortopia.server.user.UserService
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Component

/** A user in the list. [ofTheApi] is said on the user here, and [ofTheBackoffice] by a group at the provider, the last time they signed in to it. */
data class Person(
    val id: String, val name: String, val ofTheApi: Boolean, val ofTheBackoffice: Boolean, val disabled: Boolean, val activeAt: Long?, val devices: Long,
) {
    val isAdministrator get() = ofTheApi || ofTheBackoffice
}

/** An administrator of the backoffice who has no user here. */
data class Outsider(val name: String, val signedInAt: Long)

/**
 * What is said about somebody's portfolio. Only numbers, and none that tell which cards it is.
 *
 * The backoffice also knows what each card costs, so an exact value can be looked up: with one card at once, and with many each time one is added. That is why the
 * value is only roughly said, and why neither it, the languages nor what has no price is said about fewer than [ENOUGH] different cards. A small number of cards in a
 * language or without a price is only said to be small, as there can be few such cards to choose from. A source that has prices for less than half of the cards isn't
 * mentioned: one with a price for a single card would tell whether somebody has it.
 *
 * It isn't proof against an administrator who delivers false prices to find out. That is seen by all, and is in the list of deliveries.
 */
data class PortfolioNumbers(val copies: Long, val different: Long, val changedAt: Long?, private val exact: Exact) {
    /** Never on a page. */
    class Exact(val languages: Map<String?, Long>, val values: List<dk.frankbille.kortopia.server.portfolio.ValueNow>)

    data class Value(val origin: Origin, val value: String, val unpriced: String)

    val enough get() = different >= ENOUGH

    val values: List<Value> get() = if (!enough) emptyList() else exact.values.filter { it.priced * 2 >= copies }.map { Value(Origin(it.source, it.currency), Format.roughly(it.value, it.currency), few(copies - it.priced)) }

    /** The most first. Those that the server doesn't know the card of have no language. */
    val languages: List<Pair<String, String>> get() = if (!enough) emptyList() else exact.languages.entries
        .sortedWith(compareByDescending<Map.Entry<String?, Long>> { if (it.value < SMALL) 0L else it.value }.thenBy(nullsLast()) { it.key })
        .map { (language, copies) -> (language?.let(Format::language) ?: "Cards the server doesn't have") to few(copies) }

    private fun few(number: Long) = if (number < SMALL) "Fewer than $SMALL" else Format.number(number)

    override fun toString() = "$copies copies"

    companion object {
        const val ENOUGH = 10
        const val SMALL = 5
    }
}

/** What the pages about users ask the database. */
@Component
class People(
    private val db: Database, private val users: UserService, private val sessions: SessionService, private val backoffice: BackofficeSessionService,
    private val values: Values, private val settings: KortopiaProperties,
) {
    private val jdbc = db.jdbc

    fun count(): Long = users.countUsers()

    fun list(pageable: Pageable): List<Person> = describe(users.findUsers(pageable))

    fun one(user: User): Person = describe(listOf(user)).first()

    private fun describe(found: List<User>): List<Person> {
        val ids = found.map { it.id }
        val activity = users.findLastActivity(ids)
        val devices = sessions.countUsableSessions(ids)
        val administrators = if (settings.backofficeProviders.isEmpty()) emptySet() else backoffice.findAdministratorsAmong(ids)
        return found.map { Person(it.id, it.username, it.isAdministrator, it.id in administrators, it.isDisabled, activity[it.id], devices[it.id] ?: 0) }
    }

    /** They have been in the backoffice within a year, and nobody has said since that they no longer may. */
    fun outsiders(): List<Outsider> =
        backoffice.findAdministratorsWithoutUser().map { Outsider(BackofficeSessionService.publicNameOf(it.name), it.signedInAt) }

    fun portfolio(user: String): PortfolioNumbers {
        val (copies, different) = jdbc.query(
            "SELECT COUNT(*), COUNT(DISTINCT card_id) FROM portfolio_copy WHERE user_id = ? AND removed_at IS NULL", { rs, _ -> rs.getLong(1) to rs.getLong(2) }, user,
        ).first()
        val languages = HashMap<String?, Long>()
        jdbc.query(
            """SELECT k.language, COUNT(*) FROM portfolio_copy c LEFT JOIN card k ON k.id = c.card_id WHERE c.user_id = ? AND c.removed_at IS NULL GROUP BY k.language""",
            { rs -> languages[rs.getString(1)] = rs.getLong(2) }, user,
        )
        // Those that were moved up from before there was a server have only the time they were added.
        val changedAt = jdbc.query(
            """SELECT MAX(at) FROM (SELECT MAX(added_at) AS at FROM portfolio_copy WHERE user_id = ? UNION ALL SELECT MAX(removed_at) FROM portfolio_copy WHERE user_id = ?
               UNION ALL SELECT MAX(received_at) FROM portfolio_change WHERE user_id = ?) times""",
            { rs, _ -> rs.getLong(1).takeUnless { rs.wasNull() } }, user, user, user,
        ).first()
        return PortfolioNumbers(copies, different, changedAt, PortfolioNumbers.Exact(languages, values.now(user)))
    }
}
