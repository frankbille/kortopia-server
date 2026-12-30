package dk.frankbille.kortopia.server.backoffice.user

import dk.frankbille.kortopia.server.portfolio.change.PortfolioChangeRepository
import dk.frankbille.kortopia.server.portfolio.copy.PortfolioCopyRepository
import dk.frankbille.kortopia.server.portfolio.value.PortfolioWorthService
import dk.frankbille.kortopia.server.session.BackofficeSessionService
import dk.frankbille.kortopia.server.session.MembershipService
import dk.frankbille.kortopia.server.session.SessionService
import dk.frankbille.kortopia.server.settings.KortopiaProperties
import dk.frankbille.kortopia.server.user.IdentityService
import dk.frankbille.kortopia.server.user.User
import dk.frankbille.kortopia.server.user.UserService
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service

/** What the pages about users show, put together. Nothing is changed here. */
@Service
class UserPageService(
    private val userService: UserService,
    private val identityService: IdentityService,
    private val sessionService: SessionService,
    private val backofficeSessionService: BackofficeSessionService,
    private val membershipService: MembershipService,
    private val portfolioCopyRepository: PortfolioCopyRepository,
    private val portfolioChangeRepository: PortfolioChangeRepository,
    private val portfolioLanguageRepository: PortfolioLanguageRepository,
    private val portfolioWorthService: PortfolioWorthService,
    private val properties: KortopiaProperties,
) {

    fun findPeople(pageable: Pageable): List<PersonRow> = describePeople(userService.findUsers(pageable))

    fun describePerson(user: User): PersonRow = describePeople(listOf(user)).first()

    /** The same as [findPeople], with how many cards each has. */
    fun findOwners(pageable: Pageable): List<PortfolioOwnerRow> = describeOwners(userService.findUsers(pageable))

    fun describeOwner(userId: String): PortfolioOwnerRow = describeOwners(listOf(userService.getUser(userId))).first()

    /** They have been in the backoffice within a year, and nobody has said since that they no longer may. */
    fun findOutsiders(): List<OutsiderRow> =
        backofficeSessionService
            .findAdministratorsWithoutUser()
            .map { OutsiderRow(BackofficeSessionService.publicNameOf(it.name), it.signedInAt) }

    fun describeWaysToSignIn(user: SignInFacts): String {
        val providers =
            identityService
                .findIdentities(user.userId)
                .map { it.provider }
                .distinct()
                .map { properties.providers[it]?.name?.ifBlank { null } ?: it }
        val password = "a password".takeIf { user.hasPassword }
        return (listOfNotNull(password) + providers)
            .joinToString(" or ")
            .ifEmpty { "nothing yet" }
            .replaceFirstChar(Char::uppercase)
    }

    fun findDevices(userId: String): List<DeviceRow> =
        sessionService
            .findUsableSessions(userId)
            .map(::DeviceRow)

    /** Whether a group at a provider decides who may use the server, see `ProviderUserService`. */
    fun isGroupDeciding(): Boolean =
        properties
            .providers
            .values
            .any { membershipService.isDecidedBy(it.issuer) }

    fun isSignUpOpen(): Boolean = properties.signUp

    fun findPortfolioNumbers(userId: String): PortfolioNumbers {
        val copies = portfolioCopyRepository.countByUserIdAndRemovedAtIsNull(userId)
        val different = portfolioCopyRepository.countDifferentCards(userId)
        val languages = portfolioLanguageRepository.countByLanguage(userId)
        // Those that were moved up from before there was a server have only the time they were added.
        val changedAt =
            listOfNotNull(
                portfolioCopyRepository.findLastAddedAt(userId),
                portfolioCopyRepository.findLastRemovedAt(userId),
                portfolioChangeRepository.findLastReceivedAt(userId),
            ).maxOrNull()
        return PortfolioNumbers(
            copies,
            different,
            changedAt,
            ExactPortfolio(languages, portfolioWorthService.calculateValuesNow(userId)),
        )
    }

    private fun describeOwners(users: List<User>): List<PortfolioOwnerRow> {
        val copies =
            portfolioCopyRepository
                .countCopies(users.map { it.id }.toTypedArray())
                .associate { it.userId to it.copies }
        return describePeople(users).map { PortfolioOwnerRow(it, copies[it.id] ?: 0) }
    }

    private fun describePeople(users: List<User>): List<PersonRow> {
        val userIds = users.map { it.id }
        val activity = userService.findLastActivity(userIds)
        val devices = sessionService.countUsableSessions(userIds)
        val administrators =
            if (properties.backofficeProviders.isEmpty()) {
                emptySet()
            } else {
                backofficeSessionService.findAdministratorsAmong(userIds)
            }
        return users.map {
            PersonRow(
                id = it.id,
                name = it.username,
                isAdministratorOfTheApi = it.isAdministrator,
                isAdministratorOfTheBackoffice = it.id in administrators,
                isDisabled = it.isDisabled,
                activeAt = activity[it.id],
                devices = devices[it.id] ?: 0,
            )
        }
    }
}
