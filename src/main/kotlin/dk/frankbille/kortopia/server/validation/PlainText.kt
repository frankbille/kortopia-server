package dk.frankbille.kortopia.server.validation

import jakarta.validation.Constraint
import jakarta.validation.Payload
import kotlin.reflect.KClass

/**
 * A name or the like: not blank, not too long, and without what isn't text, such as line feeds or half a character.
 * Null is allowed, as with all constraints.
 */
@Target(AnnotationTarget.FIELD)
@Constraint(validatedBy = [PlainTextValidator::class])
annotation class PlainText(
    val max: Int,
    val message: String,
    val groups: Array<KClass<*>> = [],
    val payload: Array<KClass<out Payload>> = [],
)
