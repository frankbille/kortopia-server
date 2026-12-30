package dk.frankbille.kortopia.server.portfolio.move

import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.portfolio.Phone
import dk.frankbille.kortopia.server.portfolio.add
import dk.frankbille.kortopia.server.portfolio.alter
import dk.frankbille.kortopia.server.portfolio.copyId
import dk.frankbille.kortopia.server.portfolio.remove
import dk.frankbille.kortopia.server.portfolio.restore
import dk.frankbille.kortopia.server.session.SessionService
import dk.frankbille.kortopia.server.user.UserService
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** What becomes of a portfolio that is moved to another user, and what the devices of both hear and may still do. */
class PortfolioMoveServiceTest {

    private val server = Server.shared

    @BeforeEach
    fun reset() = server.reset()

    private fun phone(
        user: String,
        device: String = "one",
    ) = Phone(server.signedIn(user, device))

    private fun id(user: String) = server.bean<UserService>().findUserByLogin(user)!!.id

    private fun move(
        from: String,
        to: String,
    ) {
        val administrator = server.bean<SessionService>().authenticate(server.admin().key!!)!!
        server.bean<PortfolioMoveService>().movePortfolio(administrator, id(from), id(to))
    }

    @Nested
    inner class OfflineDevices {

        @Test
        fun `a waiting change, a removal and an undone trade do nothing to the cards that were moved`() {
            val online = phone("anna", "one")
            val offline = phone("anna", "two")
            val changed = add()
            val removed = add()
            val traded = add()
            online.sync(changed, removed, traded)
            offline.sync()
            online.sync(remove(traded.copyId))
            val ben = phone("ben")

            move("anna", "ben")
            ben.sync()
            assertThat(ben.copies.keys).containsExactlyInAnyOrder(changed.copyId, removed.copyId)

            val new = add()
            val refused =
                offline.sync(
                    alter(changed.copyId, condition = "played"),
                    remove(removed.copyId),
                    restore(traded.copyId),
                    new,
                )
            assertThat(refused).isEmpty()
            assertThat(offline.copies.keys).containsExactly(new.copyId)
            assertThat(online.fresh().keys).containsExactly(new.copyId)
            assertThat(ben.fresh()).isEqualTo(ben.copies)
        }
    }
}
