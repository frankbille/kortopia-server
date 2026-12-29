package dk.frankbille.kortopia.server

import com.networknt.schema.InputFormat
import com.networknt.schema.Schema
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import org.yaml.snakeyaml.Yaml
import tools.jackson.databind.JsonNode
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.node.ObjectNode
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

/**
 * `api/openapi.yaml`, and the check that the server does what it says. Every answer in the tests goes through [check].
 */
object Contract {

    private val METHODS = setOf("get", "post", "put", "patch", "delete")
    private val json = ObjectMapper()
    private val document =
        json.valueToTree<ObjectNode>(Yaml().load<Map<String, Any>>(Files.readString(Path.of("api/openapi.yaml"))))

    /** Answers may not have a field that isn't written down, although apps must ignore those. */
    private val strict =
        document.deepCopy().also {
            closeObjects(it.get("components").get("schemas"))
            closeObjects(it.get("paths"))
        }
    private val registry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
    private val schemas = ConcurrentHashMap<String, Schema>()

    data class Operation(
        val method: String,
        val path: String,
    )

    val operations: Set<Operation> =
        buildSet {
            document.get("paths").properties().forEach { (path, item) ->
                item
                    .properties()
                    .map { it.key }
                    .filter { it in METHODS }
                    .forEach { add(Operation(it.uppercase(), path)) }
            }
        }

    /** The texts that a schema allows, in the order they are written. */
    fun allowedTexts(schema: String): List<String> =
        document
            .get("components")
            .get("schemas")
            .get(schema)
            .get("enum")
            .values()
            .map { it.asString() }

    /**
     * The schemas used in JSON answers that don't allow more fields. A generated client would refuse an answer from a
     * newer server.
     */
    fun closedAnswers(): Set<String> {
        val found = sortedSetOf<String>()
        val seen = HashSet<String>()

        fun look(
            node: JsonNode,
            name: String,
        ) {
            if (node.get("additionalProperties")?.let { it.isBoolean && !it.asBoolean() } == true) found += name
            node.get("\$ref")?.takeIf { it.isString }?.asString()?.let { ref ->
                if (seen.add(
                        ref,
                    )
                ) {
                    look(
                        ref.removePrefix("#/").split('/').fold(document as JsonNode) { at, key -> at.get(key) },
                        ref.substringAfterLast('/'),
                    )
                }
            }
            node.forEach { look(it, name) }
        }
        document.get("paths").properties().forEach { (path, item) ->
            item.forEach { operation -> operation.get("responses")?.let { look(it, path) } }
        }
        return found
    }

    /** @param path without `/api/v1` and without the query */
    fun check(
        method: String,
        path: String,
        status: Int,
        contentType: String?,
        body: ByteArray,
    ) {
        val (template, item) =
            strict
                .get("paths")
                .properties()
                .filter { (template, _) -> matches(template, path) }
                .minByOrNull { (template, _) -> template.count { it == '{' } } ?: error("$path isn't in the contract")
        val operation = item.get(method.lowercase()) ?: error("$method $template isn't in the contract")
        if (status == 503 && operation.get("responses").get("503") == null) {
            // Can be the answer to anything, so it is said once, at the top of the contract.
            val saysUnavailable =
                contentType?.substringBefore(';') == "application/problem+json" &&
                    json.readTree(body).get("code")?.asString() == "unavailable"
            check(saysUnavailable) { "$method $template answers 503: ${String(body)}" }
            return validate(
                "$method $template 503",
                json.createObjectNode().put("\$ref", "#/components/schemas/Problem"),
                String(body),
            )
        }
        val response =
            resolve(
                operation.get("responses").get("$status")
                    ?: error(
                        "$method $template doesn't say that it can answer $status: " +
                            String(body.copyOf(minOf(body.size, 500))),
                    ),
            )
        val content = response.get("content")
        if (content == null) {
            check(body.isEmpty()) { "$method $template answers $status with a body, and the contract has none" }
            return
        }
        val type = contentType?.substringBefore(';')
        val media =
            content.get(type)
                ?: error(
                    "$method $template answers $status as $type, and the contract says " +
                        content.properties().map { it.key },
                )
        if (type == null || !(type.endsWith("/json") || type.endsWith("+json"))) return // not the lines of NDJSON
        validate("$method $template $status", media.get("schema"), String(body))
    }

    /** One line of a list that is sent as NDJSON. */
    fun checkLine(
        schema: String,
        line: String,
    ) = validate("line $schema", json.createObjectNode().put("\$ref", "#/components/schemas/$schema"), line)

    /** What the tests send has to follow the contract too, unless they send something wrong on purpose. */
    fun checkRequest(
        method: String,
        path: String,
        body: String,
    ) {
        val item =
            strict.get("paths").properties().filter { matches(it.key, path) }.minBy { (template, _) ->
                template.count { it == '{' }
            }
        val schema =
            item.value
                .get(method.lowercase())
                .get("requestBody")
                ?.get("content")
                ?.get("application/json")
                ?.get("schema")
                ?: error("$method $path takes no JSON")
        validate("request $method ${item.key}", schema, body)
    }

    private fun validate(
        name: String,
        schema: JsonNode,
        body: String,
    ) {
        val compiled =
            schemas.computeIfAbsent(name) {
                registry.getSchema(
                    (schema.deepCopy() as ObjectNode).also { it.set("components", strict.get("components")) },
                )
            }
        val errors = compiled.validate(body, InputFormat.JSON)
        check(errors.isEmpty()) {
            "$name doesn't follow the contract:\n${errors.take(5).joinToString("\n")}\n${body.take(1000)}"
        }
    }

    private fun matches(
        template: String,
        path: String,
    ): Boolean = Regex(template.split(Regex("\\{[^}]+}")).joinToString("[^/]+") { Regex.escape(it) }).matches(path)

    private fun resolve(node: JsonNode): JsonNode {
        val ref = node.get("\$ref")?.asString() ?: return node
        return ref.removePrefix("#/").split('/').fold(strict as JsonNode) { at, key -> at.get(key) }
    }

    private fun closeObjects(node: JsonNode) {
        if (node is ObjectNode && node.get("properties") is ObjectNode && !node.has("additionalProperties")) {
            node.put("additionalProperties", false)
        }
        node.forEach(::closeObjects)
    }
}
