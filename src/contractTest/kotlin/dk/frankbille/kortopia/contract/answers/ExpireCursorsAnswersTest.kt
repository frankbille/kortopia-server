package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.kept.KeptAnswers
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.PhoneChanges
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test

/** An administrator makes every app fetch everything again. */
class ExpireCursorsAnswersTest {

    private val server = TestServer()
    private val kept = KeptAnswers()

    @AfterAll
    fun stop() {
        server.close()
    }

    @Test
    fun `every kind of cursor is refused afterwards`() {
        val phone = server.newUser("thit")
        kept.callUser(phone.get("/me").text("id"), "Thit")
        val cards = phone.get("/changes/cards").expect(200).text("cursor")
        val prices = phone.get("/changes/prices").expect(200).text("cursor")
        val portfolio = PhoneChanges.sync(phone).expect(200).text("cursor")
        val values = phone.get("/portfolio/values").expect(200).text("cursor")

        val answer = server.administrator().post("/admin/expire-cursors")

        kept.compare("administration/cursors-expired", answer)
        kept.compare("administration/expired-card-cursor", phone.get("/changes/cards?cursor=$cards"))
        kept.compare("administration/expired-price-cursor", phone.get("/changes/prices?cursor=$prices"))
        kept.compare("administration/expired-portfolio-cursor", PhoneChanges.syncFrom(phone, portfolio))
        kept.compare("administration/expired-values-cursor", phone.get("/portfolio/values?cursor=$values"))
    }
}
