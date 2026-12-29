package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client

/** Every page of a feed with one thing on each, from the first until there is no more. */
object Pages {

    fun oneByOne(
        phone: Client,
        feed: String,
    ): List<Answer> {
        val pages = mutableListOf(phone.get("$feed?limit=1").expect(200))
        while (pages.last().json.get("more").asBoolean()) {
            check(pages.size < 100) { "The pages of $feed never end" }
            pages += phone.get("$feed?limit=1&cursor=${pages.last().text("cursor")}").expect(200)
        }
        return pages
    }
}
