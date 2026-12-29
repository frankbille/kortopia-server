package dk.frankbille.kortopia.contract.document

import org.yaml.snakeyaml.Yaml
import java.nio.file.Files
import java.nio.file.Path

/** What `api/openapi.yaml` says there is. */
object ContractDocument {

    private val METHODS = setOf("get", "post", "put", "patch", "delete")
    private val CODE = Regex("""`([a-z]+(?:_[a-z]+)*)`""")
    private val text = Files.readString(Path.of("api", "openapi.yaml"))

    @Suppress("UNCHECKED_CAST")
    private val document = Yaml().load<Map<String, Any>>(text)

    val operations: List<Operation> = fields(document, "paths").flatMap { (path, item) ->
        fields(item)
            .filterKeys { it in METHODS }
            .map { (method, operation) ->
                Operation(
                    method.uppercase(),
                    path,
                    fields(operation)["operationId"].toString(),
                    fields(operation, "responses").keys.map { it.toInt() }.toSet(),
                )
            }
    }

    /** All words that are written as `code`, also those that are something else than the code of an error. */
    val wordsInCodeStyle: Set<String> = CODE.findAll(text).map { it.groupValues[1] }.toSet()

    /** Of two operations that fit, the one without a name in braces: `/cards/lookup` isn't a card. */
    fun operationOf(request: String): Operation? =
        operations.filter { it.isIn(request) }.minByOrNull { operation -> operation.path.count { it == '{' } }

    @Suppress("UNCHECKED_CAST")
    private fun fields(
        value: Any?,
        vararg names: String,
    ): Map<String, Any> =
        names.fold(value as Map<String, Any>) { inside, name -> inside.getValue(name) as Map<String, Any> }
}
