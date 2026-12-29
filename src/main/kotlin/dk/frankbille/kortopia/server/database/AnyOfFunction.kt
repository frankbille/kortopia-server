package dk.frankbille.kortopia.server.database

import org.hibernate.boot.model.FunctionContributions
import org.hibernate.boot.model.FunctionContributor
import org.hibernate.type.StandardBasicTypes

/**
 * `anyOf(card.id, :ids)` in a query, where `ids` is an array. It finds the same as `card.id IN :ids`, but sends the ids
 * as one value. `IN` writes each of them into the statement, which takes most of the time when there are thousands.
 * Hibernate finds this class through `META-INF/services`.
 */
class AnyOfFunction : FunctionContributor {

    override fun contributeFunctions(contributions: FunctionContributions) {
        val boolean = contributions.typeConfiguration.basicTypeRegistry.resolve(StandardBasicTypes.BOOLEAN)
        contributions.functionRegistry.registerPattern("anyOf", "(?1=any(?2))", boolean)
    }
}
