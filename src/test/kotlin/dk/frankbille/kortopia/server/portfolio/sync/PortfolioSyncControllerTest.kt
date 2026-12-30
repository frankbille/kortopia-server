package dk.frankbille.kortopia.server.portfolio.sync

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import dk.frankbille.kortopia.server.Answer
import dk.frankbille.kortopia.server.Client
import dk.frankbille.kortopia.server.Contract
import dk.frankbille.kortopia.server.Server
import dk.frankbille.kortopia.server.fixture.price
import dk.frankbille.kortopia.server.portfolio.AT
import dk.frankbille.kortopia.server.portfolio.Local
import dk.frankbille.kortopia.server.portfolio.NOT_GRADED
import dk.frankbille.kortopia.server.portfolio.Phone
import dk.frankbille.kortopia.server.portfolio.add
import dk.frankbille.kortopia.server.portfolio.alter
import dk.frankbille.kortopia.server.portfolio.at
import dk.frankbille.kortopia.server.portfolio.change
import dk.frankbille.kortopia.server.portfolio.copy.CardCondition
import dk.frankbille.kortopia.server.portfolio.copyId
import dk.frankbille.kortopia.server.portfolio.does
import dk.frankbille.kortopia.server.portfolio.entry
import dk.frankbille.kortopia.server.portfolio.first
import dk.frankbille.kortopia.server.portfolio.gone
import dk.frankbille.kortopia.server.portfolio.graded
import dk.frankbille.kortopia.server.portfolio.have
import dk.frankbille.kortopia.server.portfolio.name
import dk.frankbille.kortopia.server.portfolio.newId
import dk.frankbille.kortopia.server.portfolio.pebblit
import dk.frankbille.kortopia.server.portfolio.remove
import dk.frankbille.kortopia.server.portfolio.restore
import dk.frankbille.kortopia.server.portfolio.time
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.slf4j.LoggerFactory
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import tools.jackson.databind.JsonNode
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.Map.entry as mapEntry

/** What `POST /portfolio/sync` takes in and tells, who sees whose copies, and what holds when much happens at once. */
class PortfolioSyncControllerTest {

    private val server = Server.shared

    @BeforeEach
    fun reset() = server.reset()

    private fun phone(
        device: String = "one",
        user: String = "anna",
    ) = Phone(server.signedIn(user, device))

    private fun codes(refused: List<JsonNode>) = refused.map { it.get("code").asString() }

    /** Sent directly, without being held against the contract. */
    private fun post(
        client: Client,
        path: String,
        body: String,
    ): Int {
        val request =
            HttpRequest
                .newBuilder(URI("http://localhost:${server.port}/api/v1$path"))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(60))
                .POST(HttpRequest.BodyPublishers.ofString(body))
        if (client.key != null) request.header("Authorization", "Bearer ${client.key}")
        return Server.http.send(request.build(), BodyHandlers.ofString()).statusCode()
    }

    @Nested
    inner class TwoPhones {

        @Test
        fun `cards added on two phones while offline are all on both afterwards`() {
            val one = phone("one")
            val two = phone("two")
            val first = add()
            val second = add()
            one.sync(first)
            two.sync(second)
            one.sync()
            assertThat(one.copies.keys).containsExactlyInAnyOrder(first.copyId, second.copyId)
            assertThat(two.copies).isEqualTo(one.copies)
        }

        @Test
        fun `a copy that both phones remove is removed once, and the others stay`() {
            val one = phone("one")
            val two = phone("two")
            val gone = add()
            val stays = add()
            one.sync(gone, stays)
            two.sync()
            assertThat(one.sync(remove(gone.copyId))).isEmpty()
            val cursor = one.cursor
            assertThat(two.sync(remove(gone.copyId))).isEmpty()
            assertThat(one.fresh().keys).containsExactly(stays.copyId)
            assertThat(two.copies.keys).containsExactly(stays.copyId)
            one.cursor = cursor
            assertThat(one.send()["removed"].toList()).describedAs("the second removal writes nothing").isEmpty()
        }

        @Test
        fun `a copy stays removed when the other phone changes its condition, and the condition is kept`() {
            val one = phone("one")
            val two = phone("two")
            val copy = add()
            one.sync(copy)
            two.sync()
            one.sync(remove(copy.copyId))
            assertThat(two.sync(alter(copy.copyId, condition = "played"))).isEmpty()
            assertThat(two.copies).isEmpty()
            assertThat(one.fresh()).isEmpty()
            one.sync(restore(copy.copyId))
            assertThat(one.copies[copy.copyId]!!.condition).isEqualTo("played")
        }

        @Test
        fun `the last to arrive wins for the same field, and different fields are both kept`() {
            val one = phone("one")
            val two = phone("two")
            val copy = add()
            one.sync(copy)
            two.sync()
            one.sync(alter(copy.copyId, condition = "mint"))
            two.sync(alter(copy.copyId, condition = "played"))
            one.sync(alter(copy.copyId, version = "reverse"))
            two.sync()
            assertThat(one.copies[copy.copyId]).isEqualTo(Local("en/moss-1", "reverse", "played"))
            assertThat(two.copies).isEqualTo(one.copies)
        }

        @Test
        fun `a request that is sent again does nothing, also when another phone has changed the copy in between`() {
            val one = phone("one")
            val two = phone("two")
            val copy = add()
            val other = add()
            one.sync(copy, other)
            val changes = arrayOf(alter(copy.copyId, condition = "mint"), remove(other.copyId))
            one.sync(*changes)
            two.sync()
            two.sync(alter(copy.copyId, condition = "played"), restore(other.copyId))
            // The answer to the first phone was lost.
            assertThat(one.sync(*changes)).isEmpty()
            assertThat(one.fresh()).isEqualTo(two.fresh())
            assertThat(one.copies[copy.copyId]!!.condition).isEqualTo("played")
            assertThat(one.copies.keys).containsExactlyInAnyOrder(copy.copyId, other.copyId)
        }
    }

    @Nested
    inner class Changes {

        @Test
        fun `a change id that comes twice in one request counts once`() {
            val one = phone()
            val copy = add()
            val id = newId()
            val refused =
                one.sync(
                    copy,
                    alter(copy.copyId, condition = "mint", id = id),
                    alter(copy.copyId, condition = "played", id = id.uppercase()),
                )
            assertThat(refused).isEmpty()
            assertThat(one.copies[copy.copyId]!!.condition).isEqualTo("mint")
        }

        @Test
        fun `adding a copy that is there does nothing, and says so when it is removed`() {
            val one = phone()
            val copy = add()
            one.sync(copy)
            one.sync(add(copy.copyId, version = "reverse"))
            assertThat(one.fresh()[copy.copyId]!!.version).isEqualTo("normal")
            one.sync(remove(copy.copyId))
            val answer = one.send(listOf(add(copy.copyId)))
            assertThat(answer["refused"].toList()).isEmpty()
            assertThat(answer["removed"].toList().map { it.asString() }).containsExactly(copy.copyId)
            assertThat(one.fresh()).isEmpty()
        }

        @Test
        fun `changes in one request are taken in order, and a removed copy can be restored`() {
            val one = phone()
            val copy = add()
            val id = copy.copyId
            one.sync(copy, alter(id, version = "reverse"), remove(id), restore(id), alter(id, condition = "mint"))
            assertThat(one.copies).containsExactly(mapEntry(id, Local("en/moss-1", "reverse", "mint")))
            one.sync(remove(id), restore(id), remove(id))
            assertThat(one.fresh()).isEmpty()
            one.sync(restore(id), restore(id))
            assertThat(one.fresh()).containsOnlyKeys(id)
        }

        @Test
        fun `a change that changes nothing isn't heard of`() {
            val one = phone()
            val copy = add(condition = "mint")
            one.sync(copy)
            val cursor = one.cursor
            one.sync(alter(copy.copyId, condition = "mint"), restore(copy.copyId))
            one.cursor = cursor
            val answer = one.send()
            assertThat(answer["copies"].toList()).isEmpty()
            assertThat(answer["cursor"].asString()).isEqualTo(cursor)
        }

        @Test
        fun `the card is given back as it was sent, also one the server has never heard of`() {
            val one = phone()
            val card =
                pebblit(7) + mapOf("id" to "ja/unheard-of-%3F", "image" to "https://pictures.invalid/pebblit.webp")
            val answer = one.send(listOf(add(card = card, version = "")))
            val copy = answer["copies"].single()
            assertThat(copy.get("card")).isEqualTo(Answer.mapper.valueToTree(card))
            assertThat(copy.get("version").asString()).isEmpty()
            assertThat(copy.get("condition").asString()).isEmpty()
            assertThat(copy.get("addedAt").asLong()).isEqualTo(AT)
        }

        @Test
        fun `ids in upper case are the same, and answers have lower case`() {
            val one = phone()
            val id = newId()
            one.sync(add(id.uppercase()))
            assertThat(one.copies).containsOnlyKeys(id)
            assertThat(one.sync(alter(id.uppercase(), condition = "mint"))).isEmpty()
            assertThat(one.copies[id]!!.condition).isEqualTo("mint")
        }

        @Test
        fun `a change to a copy that isn't there is refused, and is tried again when it is sent again`() {
            val one = phone()
            val id = newId()
            val early = alter(id, condition = "mint")
            assertThat(codes(one.sync(early, remove(id), restore(id))))
                .containsExactly("unknown_copy", "unknown_copy", "unknown_copy")
            one.sync(add(id))
            assertThat(one.sync(early)).isEmpty()
            assertThat(one.copies[id]!!.condition).isEqualTo("mint")
        }
    }

    @Nested
    inner class Conditions {

        /** The list in the contract is what the app follows, so it is held against the scale and the database. */
        @Test
        fun `every condition in the contract can be saved, both on a new copy and on one that is there`() {
            val one = phone()
            val conditions = Contract.allowedTexts("Condition")
            assertThat(conditions).isEqualTo(listOf("") + CardCondition.entries.map { it.code })
            val added = conditions.map { add(condition = it) }
            val changed = conditions.map { add(condition = if (it == "good") "mint" else "good") }

            assertThat(one.syncAll(added + changed)).isEmpty()
            assertThat(
                one.syncAll(changed.zip(conditions) { copy, to -> alter(copy.copyId, condition = to) }),
            ).isEmpty()

            for (copies in listOf(added, changed)) {
                assertThat(copies.map { one.copies.getValue(it.copyId).condition }).isEqualTo(conditions)
            }
            assertThat(one.fresh()).isEqualTo(one.copies)
        }

        /** The app works out prices with these, so a change to one is a change that phones notice. */
        @Test
        fun `every answer has the share of the price for each condition, also when nothing is new`() {
            val one = phone()
            one.sync(add(condition = "good"))

            val shares = one.send()["conditionShares"]

            assertThat(shares.properties().associate { it.key to it.value.asInt() }).isEqualTo(
                mapOf(
                    "mint" to 100,
                    "near-mint" to 100,
                    "excellent" to 90,
                    "good" to 75,
                    "light-played" to 55,
                    "played" to 40,
                    "poor" to 30,
                ),
            )
            val conditions = Contract.allowedTexts("Condition").filter { it.isNotEmpty() }
            assertThat(shares.propertyNames()).containsExactlyElementsOf(conditions)
        }

        @Test
        fun `a change of the version leaves the condition, and a condition can be taken away again`() {
            val one = phone()
            val copy = add(condition = "light-played")
            one.sync(copy, alter(copy.copyId, version = "reverse"))
            assertThat(one.copies[copy.copyId]).isEqualTo(Local("en/moss-1", "reverse", "light-played"))

            assertThat(one.sync(alter(copy.copyId, condition = ""))).isEmpty()
            assertThat(one.copies[copy.copyId]).isEqualTo(Local("en/moss-1", "reverse", ""))
        }

        @Test
        fun `an unknown condition is refused by itself, and the copy stays as it was`() {
            val one = phone()
            val copy = add(condition = "good")
            val other = add()
            one.sync(copy, other)
            val unknown = listOf("near mint", "Near-Mint", "NM", "near-mint ", " ", "psa-10")
            val refused =
                unknown.map { alter(copy.copyId, version = "reverse", condition = it) } + add(condition = "worn")
            val good = listOf(alter(other.copyId, condition = "near-mint"), add(condition = "poor"))

            val answer = one.syncAll(good.take(1) + refused + good.drop(1), wrong = true)

            assertThat(codes(answer)).hasSize(refused.size).containsOnly("invalid")
            assertThat(answer.map { it.get("id").asString() }).isEqualTo(refused.map { it["id"] })
            assertThat(one.fresh()).isEqualTo(
                mapOf(
                    copy.copyId to Local("en/moss-1", "normal", "good"),
                    other.copyId to Local("en/moss-1", "normal", "near-mint"),
                    good.last().copyId to Local("en/moss-1", "normal", "poor"),
                ),
            )
        }

        @Test
        fun `the database takes no other text, neither for what a copy is nor for what it was`() {
            val one = phone()
            val copy = add(condition = "mint")
            one.sync(copy)
            one.sync(alter(copy.copyId, condition = "good"))

            for (table in listOf("portfolio_copy", "portfolio_copy_past")) {
                assertThatThrownBy { server.jdbcTemplate.update("UPDATE $table SET condition = 'NM'") }
                    .describedAs(table)
                    .hasMessageContaining("${table}_condition_check")
            }
        }
    }

    @Nested
    @ExtendWith(OutputCaptureExtension::class)
    inner class Gradings {

        private val slab = graded(number = "00000001")

        private fun Phone.gradingOf(copy: String) = fresh().getValue(copy).grading

        private fun companies(phone: Phone) = phone.send()["gradingCompanies"].toList()

        private fun JsonNode.text(field: String) = get(field).asString()

        @Test
        fun `every grade of every company can be saved, on a new copy and on one that is there`() {
            val one = phone()
            val gradings =
                companies(one).flatMap { company ->
                    company.get("grades").toList().flatMap { grade ->
                        val code = company.text("code")
                        listOf(
                            graded(code, grade.text("code")),
                            graded(code, grade.text("code"), company.text("numberExample")),
                        )
                    }
                }
            val added = gradings.map { add(grading = it) }
            val changed = gradings.map { add() }

            assertThat(one.syncAll(added + changed)).isEmpty()
            assertThat(one.syncAll(changed.zip(gradings) { copy, to -> alter(copy.copyId, grading = to) })).isEmpty()

            for (copies in listOf(added, changed)) {
                assertThat(copies.map { one.copies.getValue(it.copyId).grading }).isEqualTo(gradings)
            }
            assertThat(one.fresh()).isEqualTo(one.copies)
        }

        @Test
        fun `every answer has the companies with their grades, also when nothing is new`() {
            val one = phone()
            one.sync(add(grading = slab))

            val answer = one.send()

            assertThat(answer["copies"].toList()).isEmpty()
            val companies = answer["gradingCompanies"].toList()
            assertThat(companies.map { it.text("code") }).containsExactly("psa", "cgc", "bgs", "tag", "ace", "ap")
            for (company in companies) {
                val code = company.text("code")
                val grades = company.get("grades").toList()
                assertThat(grades.map { it.text("code") }).describedAs(code).doesNotHaveDuplicates()
                assertThat(grades.map { it.text("name") }).describedAs(code).doesNotHaveDuplicates()
                company.get("page")?.let {
                    assertThat(it.asString()).startsWith("https://").containsOnlyOnce("{number}")
                }
                val pattern = company.text("numberPattern")
                val example = company.text("numberExample")
                assertThat(pattern).describedAs(code).startsWith("^").endsWith("$")
                assertThat(example).describedAs(code).matches(pattern)
                if (example.none { it.isLetter() }) {
                    assertThat(pattern.none { it.isLetter() }).describedAs(pattern).isTrue()
                }
            }
        }

        /** The codes are saved on phones: they must never be changed or removed. New ones can be added. */
        @Test
        fun `the codes of the grades are the ones that phones have saved`() {
            val halves =
                listOf("8.5", "8", "7.5", "7", "6.5", "6", "5.5", "5", "4.5", "4", "3.5", "3", "2.5", "2", "1.5", "1")
            val authentic = listOf("authentic", "authentic-altered")

            val codes =
                companies(phone()).associate { company ->
                    company.text("code") to company.get("grades").toList().map { it.text("code") }
                }

            assertThat(codes).isEqualTo(
                mapOf(
                    "psa" to listOf("10", "9") + halves + authentic,
                    "cgc" to listOf("pristine-10", "perfect-10", "10", "9.5", "9") + halves + authentic,
                    "bgs" to listOf("black-label-10", "pristine-10", "9.5", "9") + halves + authentic,
                    "tag" to listOf("pristine-10", "10", "9") + halves + "authentic",
                    "ace" to listOf("10", "9", "8", "7", "6", "5", "4", "3", "2", "1", "authentic"),
                    "ap" to listOf("perfect-10", "10", "9.5", "9") + halves + "authentic",
                ),
            )
        }

        @Test
        fun `an app that doesn't know of gradings changes the copy, and the grading stays`() {
            val one = phone()
            val copy = add(grading = slab)
            val id = copy.copyId
            one.sync(copy)

            one.sync(alter(id, condition = "played"), alter(id, version = "reverse"))
            assertThat(one.fresh().getValue(id)).isEqualTo(Local("en/moss-1", "reverse", "played", slab.asText()))

            one.sync(remove(id))
            one.sync(restore(id))
            assertThat(one.sync(add(id))).isEmpty()

            assertThat(one.fresh().getValue(id)).isEqualTo(Local("en/moss-1", "reverse", "played", slab.asText()))
        }

        @Test
        fun `a grading is taken away with an empty company, and the condition is still there`() {
            val one = phone()
            val copy = add(condition = "good", grading = slab)
            one.sync(copy)

            assertThat(one.sync(alter(copy.copyId, grading = NOT_GRADED))).isEmpty()

            assertThat(one.fresh().getValue(copy.copyId)).isEqualTo(Local("en/moss-1", "normal", "good"))
            val cursor = one.cursor
            assertThat(one.sync(alter(copy.copyId, grading = NOT_GRADED))).isEmpty()
            one.cursor = cursor
            val answer = one.send()
            assertThat(answer["copies"].toList()).isEmpty()
            assertThat(answer["cursor"].asString()).isEqualTo(cursor)
        }

        @Test
        fun `a condition from one device and a grading from another are both kept, whichever comes first`() {
            val one = phone("one")
            val two = phone("two")
            val first = add()
            val second = add()
            one.sync(first, second)
            two.sync()

            one.sync(alter(first.copyId, condition = "played"))
            two.sync(alter(first.copyId, grading = slab))
            two.sync(alter(second.copyId, grading = slab))
            one.sync(alter(second.copyId, condition = "played"))

            val both = Local("en/moss-1", "normal", "played", slab.asText())
            assertThat(one.fresh()).isEqualTo(mapOf(first.copyId to both, second.copyId to both))
        }

        @Test
        fun `of two gradings the last to arrive wins as a whole, also its number`() {
            val one = phone("one")
            val two = phone("two")
            val copy = add()
            one.sync(copy)
            two.sync()

            one.sync(alter(copy.copyId, grading = slab))
            two.sync(alter(copy.copyId, grading = graded("cgc", "9.5")))

            assertThat(one.gradingOf(copy.copyId)).isEqualTo(mapOf("company" to "cgc", "grade" to "9.5"))
        }

        @Test
        fun `a grading that can't be right is refused by itself, and the copy stays as it was`() {
            val one = phone()
            val copy = add(condition = "good", grading = slab)
            val other = add()
            one.sync(copy, other)
            val wrong =
                listOf(
                    graded("moss"),
                    graded("PSA"),
                    emptyMap(),
                    mapOf("grade" to "9"),
                    mapOf("company" to "psa"),
                    graded(grade = "9.5"),
                    graded(grade = "10.0"),
                    graded("ace", "8.5"),
                    graded("cgc", "black-label-10"),
                    graded(grade = ""),
                    graded(number = "0001"),
                    graded(number = "00000000001"),
                    graded(number = "A0000001"),
                    graded("tag", "9", "a0000001"),
                    graded(number = " 00000001"),
                    graded(number = "0000 0001"),
                    graded(number = ""),
                    graded(number = "\u0660\u0660\u0660\u0660\u0660\u0660\u0660\u0661"),
                    graded(number = "00000001\n"),
                    mapOf("company" to "", "grade" to "9"),
                    mapOf("company" to "", "number" to "00000001"),
                )
            val changes = wrong.map { alter(copy.copyId, version = "reverse", grading = it) }
            val refused = changes + wrong.map { add(grading = it) }
            val good = listOf(alter(other.copyId, grading = graded("tag", "9", "A0000001")), add(grading = slab))

            val answer = one.syncAll(good.take(1) + refused + good.drop(1), wrong = true)

            assertThat(codes(answer)).hasSize(refused.size).containsOnly("invalid")
            assertThat(answer.map { it.get("id").asString() }).isEqualTo(refused.map { it["id"] })
            for ((refusal, grading) in answer.zip(wrong + wrong)) {
                val number = grading["number"] as String?
                if (!number.isNullOrEmpty()) assertThat(refusal.text("detail")).doesNotContain(number.trim())
            }
            assertThat(one.fresh()).isEqualTo(
                mapOf(
                    copy.copyId to Local("en/moss-1", "normal", "good", slab.asText()),
                    other.copyId to Local("en/moss-1", "normal", "", graded("tag", "9", "A0000001").asText()),
                    good.last().copyId to Local("en/moss-1", "normal", "", slab.asText()),
                ),
            )
        }

        @Test
        fun `two copies can have the same number`() {
            val one = phone()

            assertThat(one.sync(add(grading = slab), add(grading = slab))).isEmpty()

            assertThat(one.fresh().values.map { it.grading }).containsExactly(slab.asText(), slab.asText())
        }

        @Test
        fun `one card can be there as it is and in slabs with different gradings`() {
            val one = phone()
            val plain = add()
            val nine = add(grading = slab)
            val ten = add(grading = graded("tag", "10"))

            one.sync(plain, nine, ten)

            assertThat(one.fresh().mapValues { it.value.grading }).isEqualTo(
                mapOf(plain.copyId to null, nine.copyId to slab.asText(), ten.copyId to graded("tag", "10").asText()),
            )
        }

        @Test
        fun `a grading that this version doesn't know is given out as it is, and can be replaced`() {
            val one = phone()
            val copy = add()
            one.sync(copy)
            server.jdbcTemplate.update(
                "UPDATE portfolio_copy SET grading_company = 'moss', grading_grade = 'leaf-11', " +
                    "grading_number = 'X-1'",
            )
            val unknown = mapOf("company" to "moss", "grade" to "leaf-11", "number" to "X-1")
            assertThat(one.gradingOf(copy.copyId)).isEqualTo(unknown)

            assertThat(one.sync(alter(copy.copyId, condition = "played"))).isEmpty()
            assertThat(one.gradingOf(copy.copyId)).isEqualTo(unknown)

            assertThat(one.sync(alter(copy.copyId, grading = NOT_GRADED))).isEmpty()
            assertThat(one.gradingOf(copy.copyId)).isNull()
            assertThat(one.sync(alter(copy.copyId, grading = slab))).isEmpty()
            assertThat(one.gradingOf(copy.copyId)).isEqualTo(slab.asText())
        }

        @Test
        fun `the database takes no half of a grading`() {
            val one = phone()
            val copy = add()
            one.sync(copy)
            one.sync(alter(copy.copyId, condition = "good"))

            for (half in listOf("grading_company = 'psa'", "grading_grade = '9'", "grading_number = '00000001'")) {
                assertThatThrownBy { server.jdbcTemplate.update("UPDATE portfolio_copy SET $half") }
                    .describedAs(half)
                    .hasMessageContaining("portfolio_copy_grading_check")
            }
            assertThatThrownBy {
                server.jdbcTemplate.update("UPDATE portfolio_copy_past SET grading_company = 'psa'")
            }.hasMessageContaining("portfolio_copy_past_grading_check")
        }

        @Test
        fun `a grading of the wrong kind makes the whole request unreadable, as a condition does`() {
            val one = phone()
            val good = add()
            val wrong =
                listOf(
                    add() + ("condition" to mapOf("code" to "mint")),
                    add() + ("grading" to "psa"),
                    add() + ("grading" to graded() + ("colour" to "green")),
                )

            for (change in wrong) {
                val answer = one.send(listOf(good, change), wrong = true)
                assertThat(answer.status).describedAs("$change").isEqualTo(400)
            }

            assertThat(one.fresh()).isEmpty()
        }

        @Test
        fun `no number gets into the log`(output: CapturedOutput) {
            val logger = LoggerFactory.getLogger("dk.frankbille.kortopia") as Logger
            val level = logger.level
            logger.level = Level.DEBUG
            try {
                val one = phone()
                val copy = add(grading = graded(number = "00000001"))
                one.sync(copy)
                one.sync(alter(copy.copyId, grading = graded("tag", "9", "A0000001")))
                one.syncAll(listOf(add(grading = graded(number = "A0000002"))), wrong = true)
                // Text where an object belongs, a field too many, and an object where the number belongs.
                for (grading in listOf(
                    "00000003",
                    graded(number = "00000004") + ("colour" to "green"),
                    graded() + ("number" to mapOf("of" to "00000005")),
                )) {
                    val answer = one.send(listOf(add() + ("grading" to grading)), wrong = true)
                    assertThat(answer.status).isEqualTo(400)
                    assertThat(answer.text).doesNotContain("0000000")
                }
                // The database refuses to write, both a new copy and a change.
                server.jdbcTemplate.execute(
                    "ALTER TABLE portfolio_copy ADD CONSTRAINT test_failure " +
                        "CHECK (grading_number IS DISTINCT FROM '00000006') NOT VALID",
                )
                try {
                    val failing = graded(number = "00000006")
                    for (change in listOf(add(grading = failing), alter(copy.copyId, grading = failing))) {
                        // Sent directly: the contract has no 500, and the client would say so.
                        val body = Answer.mapper.writeValueAsString(mapOf("changes" to listOf(change)))
                        assertThat(post(one.client, "/portfolio/sync", body)).isEqualTo(500)
                    }
                } finally {
                    server.jdbcTemplate.execute("ALTER TABLE portfolio_copy DROP CONSTRAINT test_failure")
                }
            } finally {
                logger.level = level
            }

            // The failures are there, so the log was heard.
            assertThat(output.all).contains("test_failure")
            for (number in listOf("A0000001", "A0000002") + (1..6).map { "0000000$it" }) {
                assertThat(output.all).doesNotContain(number)
            }
        }

        private fun Map<String, Any>.asText() = mapValues { it.value as String }
    }

    @Nested
    inner class Refusals {

        @Test
        fun `a bad change is refused by itself and the others are saved`() {
            val one = phone()
            val good = add()
            val zero = 0.toChar().toString()
            val bad =
                listOf(
                    change("add", newId(), "no uuid", "card" to pebblit(), "version" to "normal", "at" to AT),
                    add("no uuid"),
                    add() - "card",
                    add() - "version",
                    add() - "at",
                    add() + ("at" to 0),
                    add() + ("at" to 32_503_680_000_000L),
                    add(version = "x".repeat(101)),
                    add(condition = "x".repeat(41)),
                    add(condition = "psa-10"),
                    add(condition = "a${zero}b"),
                    add(card = pebblit() - "name"),
                    add(card = pebblit() + ("name" to "x".repeat(201))),
                    add(card = pebblit() + ("id" to "Moss Hollow")),
                    add(card = pebblit() + ("versions" to listOf("normal", null))),
                    add(card = pebblit() + ("versions" to List(60) { "v".repeat(100 - it % 2) })),
                    add() + ("type" to "burn"),
                    add() - "type",
                    alter(good.copyId),
                    remove(good.copyId) - "at",
                )
            val refused = one.syncAll(listOf(good) + bad, wrong = true)
            assertThat(codes(refused)).hasSize(bad.size).containsOnly("invalid")
            assertThat(refused.map { it.get("id").asString() }).isEqualTo(bad.map { it["id"] })
            assertThat(one.fresh()).containsOnlyKeys(good.copyId)
        }

        @Test
        fun `half of a pair of characters is refused`() {
            val one = phone()
            // Written as an escape in the JSON: a lone half can't be sent as it is.
            val change = Answer.mapper.writeValueAsString(add(version = "HALF")).replace("HALF", "\\ud800")
            val answer = one.client.post("/portfolio/sync", """{"changes":[$change]}""", wrong = true)
            assertThat(codes(answer["refused"].toList())).containsExactly("invalid")
        }

        @Test
        fun `a request that can't be read saves nothing`() {
            val one = phone()
            val good = add()
            for (body in listOf(
                "{",
                "{}",
                """{"changes":null}""",
                """{"changes":[null]}""",
                """{"changes":[],"limit":0}""",
                """{"changes":[],"limit":2001}""",
                """{"changes":[],"user":"b"}""",
            )) {
                val answer = one.client.post("/portfolio/sync", body, wrong = true)
                assertThat(answer.status).describedAs(body).isEqualTo(400)
            }
            assertThat(one.send(listOf(good, add() + ("owner" to "b")), wrong = true).status).isEqualTo(400)
            assertThat(one.send(listOf(good, add(card = pebblit() + ("price" to 1))), wrong = true).status)
                .isEqualTo(400)
            assertThat(one.send(List(5001) { add() }, wrong = true).status).isEqualTo(400)
            assertThat(one.fresh()).isEmpty()
        }

        @Test
        fun `a portfolio has at most 200000 copies, and removed ones count too`() {
            val one = phone()
            val kept = add()
            val removed = add()
            one.sync(kept, removed, remove(removed.copyId))
            val user =
                server.jdbcTemplate.queryForObject(
                    "SELECT id FROM app_user WHERE username = 'anna'",
                    String::class.java,
                )!!
            server.jdbcTemplate.update(
                """WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < 199998)
                   INSERT INTO portfolio_copy (user_id, id, card_id, card, version, condition,
                       added_at, removed_at, rev)
                   SELECT ?, 'filler-' || CAST(i AS TEXT), 'en/moss-1', '{}', '', '', 1, NULL, 0 FROM n""",
                user,
            )
            val over = add()
            val answer = one.send(listOf(over, restore(removed.copyId)))
            assertThat(codes(answer["refused"].toList())).containsExactly("too_many")
            assertThat(answer["refused"].first().get("id").asString()).isEqualTo(over["id"])
            val imported = one.client.post("/portfolio/import", mapOf("entries" to listOf(entry())))
            assertThat(imported.status).isEqualTo(400)
            assertThat(imported["code"].asString()).isEqualTo("too_many")
            assertThat(codes(one.send(listOf(remove(kept.copyId), over))["refused"].toList()))
                .containsExactly("too_many")
        }

        @Test
        fun `a cursor that isn't one saves nothing`() {
            val one = phone()
            for (cursor in listOf("nonsense", "eA")) {
                one.cursor = cursor
                val answer = one.send(listOf(add()))
                assertThat(answer.status).isEqualTo(400)
            }
            one.cursor = null
            assertThat(one.fresh()).isEmpty()
        }
    }

    @Nested
    inner class Pages {

        @Test
        fun `a first upload of 5000 changes is saved and read back in pages`() {
            val one = phone()
            val changes = List(5000) { add() }
            assertThat(one.syncAll(changes, limit = 1999)).isEmpty()
            assertThat(one.copies).hasSize(5000)
            assertThat(one.syncAll(changes)).isEmpty()
            assertThat(one.fresh()).hasSize(5000)
        }

        @Test
        fun `pages give every copy once, and removed copies only to who may have them`() {
            val one = phone()
            val copies = List(7) { add() }
            one.sync(*copies.toTypedArray())
            val reader = phone("two")
            reader.sync(limit = 3)
            assertThat(reader.copies).hasSize(7)
            one.sync(
                remove(copies[0].copyId),
                remove(copies[1].copyId),
                remove(copies[2].copyId),
                alter(copies[3].copyId, condition = "played"),
            )

            val first = reader.send(limit = 3)
            assertThat(first["more"].asBoolean()).isTrue()
            assertThat(first["copies"].size() + first["removed"].size()).isEqualTo(3)
            reader.take(first)
            reader.sync(limit = 1)
            assertThat(reader.copies).isEqualTo(one.fresh()).hasSize(4)

            val fresh = phone("three")
            val page = fresh.send(limit = 4)
            assertThat(page["removed"].toList()).isEmpty()
            assertThat(page["more"].asBoolean()).isFalse()
        }

        @Test
        fun `an expired cursor saves nothing, and sending the copies again loses and doubles nothing`() {
            val one = phone("one")
            val two = phone("two")
            val kept = add(condition = "mint")
            val removedElsewhere = add()
            one.sync(kept, removedElsewhere)
            two.sync()
            two.sync(remove(removedElsewhere.copyId))
            assertThat(server.admin().post("/admin/expire-cursors").status).isEqualTo(204)

            val queued = add()
            val refused = one.send(listOf(queued))
            assertThat(refused.status).isEqualTo(410)
            assertThat(refused["code"].asString()).isEqualTo("cursor_expired")
            assertThat(two.fresh()).containsOnlyKeys(kept.copyId)

            // As the contract says: everything without a cursor, then every copy that didn't come, with new change ids.
            val local = listOf(kept.copyId, removedElsewhere.copyId, queued.copyId)
            one.cursor = null
            one.copies.clear()
            one.sync()
            val missing = local.filter { it !in one.copies }
            assertThat(one.syncAll(missing.map { add(it) })).isEmpty()
            assertThat(one.copies).containsOnlyKeys(kept.copyId, queued.copyId)
            assertThat(one.copies[kept.copyId]!!.condition).isEqualTo("mint")
            assertThat(one.fresh()).isEqualTo(one.copies)
        }
    }

    @Nested
    inner class Safety {

        @Test
        fun `another user can't read, change, remove, restore or detect a copy`() {
            val owner = phone(user = "anna")
            val other = phone(user = "bert")
            val copy = add(condition = "mint")
            val removed = add()
            val removal = remove(removed.copyId)
            owner.sync(copy, removed, removal)

            other.sync()
            assertThat(other.copies).isEmpty()
            // The same answers as for ids that nobody has.
            val refused =
                other.sync(alter(copy.copyId, condition = "poor"), remove(copy.copyId), restore(removed.copyId))
            val nobody = other.sync(alter(newId(), condition = "poor"), remove(newId()), restore(newId()))
            assertThat(refused.map { it.get("code").asString() to it.get("detail").asString() })
                .isEqualTo(nobody.map { it.get("code").asString() to it.get("detail").asString() })
                .hasSize(3)
            assertThat(owner.fresh()).containsExactly(mapEntry(copy.copyId, Local("en/moss-1", "normal", "mint")))

            // The same ids are a copy and a change of their own.
            val answer =
                other.send(
                    listOf(
                        add(removed.copyId, version = "reverse"),
                        add(copy.copyId, version = "reverse", id = removal["id"] as String),
                    ),
                )
            assertThat(answer["refused"].toList()).isEmpty()
            assertThat(answer["removed"].toList()).isEmpty()
            assertThat(other.fresh().values.map { it.version }).containsExactly("reverse", "reverse")
            assertThat(owner.fresh()[copy.copyId]!!.version).isEqualTo("normal")
        }

        @Test
        fun `another user's cursor is expired, and saves nothing`() {
            val owner = phone(user = "anna")
            owner.sync(add())
            for (other in listOf(phone(user = "bert"), Phone(server.admin()))) {
                other.cursor = owner.cursor
                val answer = other.send(listOf(add()))
                assertThat(answer.status).isEqualTo(410)
                other.cursor = null
                assertThat(other.fresh()).isEmpty()
            }
        }

        @Test
        fun `nobody without a user's session gets to a portfolio`() {
            val body =
                Answer.mapper.writeValueAsString(mapOf("changes" to listOf(add()), "entries" to emptyList<Any>()))
            for ((client, status) in listOf(server.anonymous() to 401, server.sync() to 403)) {
                for (path in listOf("/portfolio/sync", "/portfolio/import")) {
                    // Sent directly: the contract doesn't write down 403 here.
                    assertThat(post(client, path, body)).isEqualTo(status)
                }
            }
        }

        @Test
        fun `deleting a user removes every row of their portfolio`() {
            val one = phone(user = "anna")
            val other = phone(user = "bert")
            val copy = add()
            one.sync(copy, add(), remove(copy.copyId))
            other.sync(add())
            assertThat(one.client.post("/me/delete", emptyMap<String, Any>()).status).isEqualTo(204)
            assertThat(rows("portfolio_copy")).isEqualTo(1)
            assertThat(rows("portfolio_change")).isEqualTo(1)
        }

        private fun rows(table: String) =
            server.jdbcTemplate.queryForObject("SELECT COUNT(*) FROM $table", Int::class.java)

        @Test
        fun `a trade is saved whole or not at all`() {
            val one = phone()
            val given = add()
            one.sync(given)
            val before = one.cursor
            // Makes the last thing a request writes fail: two changes of one request have the same time of arrival.
            // The copies have been written by then.
            server.jdbcTemplate.update("DELETE FROM portfolio_change")
            server.jdbcTemplate.execute("CREATE UNIQUE INDEX test_failure ON portfolio_change (received_at)")
            val got = add()
            val trade = listOf(remove(given.copyId), got)
            try {
                // Sent directly: the contract has no 500, and the client would say so.
                val status =
                    post(one.client, "/portfolio/sync", Answer.mapper.writeValueAsString(mapOf("changes" to trade)))
                assertThat(status).isEqualTo(500)
            } finally {
                server.jdbcTemplate.execute("DROP INDEX test_failure")
            }
            assertThat(one.fresh()).containsOnlyKeys(given.copyId)
            one.cursor = before
            assertThat(one.send()["cursor"].asString()).isEqualTo(before)
            one.syncAll(trade)
            assertThat(one.fresh()).containsOnlyKeys(got.copyId)
        }

        @Test
        fun `many requests at once lose and double nothing, and a reader misses no change`() {
            val writers = 8
            val rounds = 15
            val pool = Executors.newFixedThreadPool(writers + 3)
            val done = AtomicBoolean()
            try {
                val readers =
                    List(3) { number ->
                        val reader = phone("reader$number")
                        pool.submit<Phone> {
                            while (!done.get()) reader.sync(limit = 7)
                            reader.sync(limit = 7)
                            reader
                        }
                    }
                val expected =
                    List(writers) { number ->
                        val writer = phone("writer$number")
                        pool.submit<Set<String>> {
                            val mine = mutableSetOf<String>()
                            repeat(rounds) {
                                val added = List(4) { add() }
                                // Sent twice at the same time now and then, as after an answer that was slow to come.
                                val changes =
                                    added + remove(added[0].copyId) + alter(added[1].copyId, condition = "played")
                                val again = if (it % 5 == 0) sendToo(writer.client, changes) else null
                                assertThat(writer.send(changes, limit = 1)["refused"].toList()).isEmpty()
                                again?.let { status -> assertThat(status.get()).isEqualTo(200) }
                                mine += added.drop(1).map { change -> change.copyId }
                            }
                            mine
                        }
                    }.flatMap { it.get() }.toSet()
                done.set(true)

                val all = phone("check").fresh()
                assertThat(all.keys).isEqualTo(expected)
                assertThat(all.values.count { it.condition == "played" }).isEqualTo(writers * rounds)
                for (reader in readers) assertThat(reader.get().copies).isEqualTo(all)
            } finally {
                done.set(true)
                pool.shutdownNow()
            }
        }

        private fun sendToo(
            client: Client,
            changes: List<Any>,
        ) = CompletableFuture.supplyAsync {
            client.post("/portfolio/sync", mapOf("changes" to changes)).status
        }
    }
}
