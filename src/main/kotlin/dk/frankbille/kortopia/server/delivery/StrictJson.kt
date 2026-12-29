package dk.frankbille.kortopia.server.delivery

import dk.frankbille.kortopia.server.web.safeText
import tools.jackson.core.StreamReadFeature
import tools.jackson.databind.DatabindException
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.MapperFeature
import tools.jackson.databind.cfg.CoercionAction
import tools.jackson.databind.cfg.CoercionInputShape
import tools.jackson.databind.exc.UnrecognizedPropertyException
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import tools.jackson.databind.type.LogicalType
import tools.jackson.module.kotlin.kotlinModule
import kotlin.reflect.KClass

private const val LONGEST_FIELD_NAME = 40

/**
 * For what is delivered. Nothing is turned into something else on the way, as 12.5 into the amount 12, or the number 7
 * into a name.
 */
object StrictJson {

    private val mapper: JsonMapper =
        JsonMapper
            .builder()
            .addModule(kotlinModule())
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .withCoercionConfig(LogicalType.Textual) { config ->
                config
                    .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail)
            }.build()

    /** Null when it isn't an object. */
    fun readObject(text: String): ObjectNode? = runCatching { mapper.readTree(text) }.getOrNull() as? ObjectNode

    /** The line as [type]. Fields that aren't in it are refused. */
    fun <T : Any> convertLine(
        line: ObjectNode,
        type: KClass<T>,
    ): T =
        try {
            mapper.treeToValue(line, type.java)
        } catch (exception: UnrecognizedPropertyException) {
            val field = safeText(exception.propertyName, LONGEST_FIELD_NAME)
            throw LineRefusedException(LineErrorCode.INVALID, "There is no field called '$field'")
        } catch (exception: DatabindException) {
            val field =
                exception.path
                    .firstOrNull()
                    ?.propertyName
            val detail =
                if (field == null) {
                    "The line doesn't follow the contract"
                } else {
                    "'$field' doesn't have the right kind of value"
                }
            throw LineRefusedException(LineErrorCode.INVALID, detail)
        }
}

/** The text of a field, if it is one. */
fun ObjectNode.findText(field: String): String? =
    get(field)
        ?.takeIf { it.isString }
        ?.asString()
