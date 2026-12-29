package dk.frankbille.kortopia.server.card

import jakarta.validation.Constraint
import jakarta.validation.Payload
import kotlin.reflect.KClass

/** At most 1000 ids of cards. */
@Target(AnnotationTarget.FIELD)
@Constraint(validatedBy = [CardIdsValidator::class])
annotation class CardIds(
    val message: String = "Send at most 1000 card ids",
    val groups: Array<KClass<*>> = [],
    val payload: Array<KClass<out Payload>> = [],
)
