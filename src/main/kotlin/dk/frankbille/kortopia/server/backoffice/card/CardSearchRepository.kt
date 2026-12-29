package dk.frankbille.kortopia.server.backoffice.card

import dk.frankbille.kortopia.server.card.Card
import dk.frankbille.kortopia.server.card.index.CardIndexEntry
import jakarta.persistence.EntityManager
import jakarta.persistence.criteria.CriteriaBuilder
import jakarta.persistence.criteria.Predicate
import jakarta.persistence.criteria.Root
import org.springframework.stereotype.Repository

private const val ESCAPE = '\\'

/**
 * Searching in `card_index`. How many words there are differs, which the text of a query can't say, so the queries are
 * built with the criteria of JPA. What was typed is only ever a parameter.
 */
@Repository
class CardSearchRepository(
    private val entityManager: EntityManager,
) {

    fun countFound(
        searchWords: SearchWords,
        language: String?,
    ): Long {
        val builder = entityManager.criteriaBuilder
        val query = builder.createQuery(Long::class.javaObjectType)
        val entry = query.from(CardIndexEntry::class.java)
        val conditions = buildConditions(builder, entry, searchWords, language)
        query
            .select(builder.count(entry))
            .where(*conditions.toTypedArray())
        return entityManager
            .createQuery(query)
            .singleResult
    }

    /** Those with exactly that name first, and removed ones last. */
    fun findCardIds(
        searchWords: SearchWords,
        language: String?,
        offset: Int,
        limit: Int,
    ): List<String> {
        val builder = entityManager.criteriaBuilder
        val query = builder.createQuery(String::class.java)
        val entry = query.from(CardIndexEntry::class.java)
        val card = query.from(Card::class.java)
        val isSameCard = builder.equal(card.get<String>("id"), entry.get<String>("cardId"))
        val conditions = buildConditions(builder, entry, searchWords, language) + isSameCard
        val isExact = builder.like(entry.get("names"), searchWords.exactNamePattern, ESCAPE)
        val exactFirst =
            builder
                .selectCase<Int>()
                .`when`(isExact, 0)
                .otherwise(1)
        query
            .select(card.get("id"))
            .where(*conditions.toTypedArray())
            .orderBy(
                builder.asc(card.get<Boolean>("isRemoved")),
                builder.asc(exactFirst),
                builder.asc(card.get<String>("language")),
                builder.asc(card.get<String>("setId")),
                builder.asc(card.get<Int>("position")),
                builder.asc(card.get<String>("id")),
            )
        return entityManager
            .createQuery(query)
            .setFirstResult(offset)
            .setMaxResults(limit)
            .resultList
    }

    private fun buildConditions(
        builder: CriteriaBuilder,
        entry: Root<CardIndexEntry>,
        searchWords: SearchWords,
        language: String?,
    ): List<Predicate> {
        val words =
            searchWords.words.map {
                builder.or(
                    builder.like(entry.get("names"), it.namePattern, ESCAPE),
                    builder.like(entry.get("keys"), it.numberPattern, ESCAPE),
                    builder.like(entry.get("keys"), it.idPattern, ESCAPE),
                )
            }
        val inLanguage = language?.let { builder.like(entry.get("cardId"), "$it/%") }
        return words + listOfNotNull(inLanguage)
    }
}
