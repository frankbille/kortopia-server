package dk.frankbille.kortopia.contract.access

import dk.frankbille.kortopia.contract.document.ContractDocument
import dk.frankbille.kortopia.contract.http.Answer
import dk.frankbille.kortopia.contract.http.Client
import dk.frankbille.kortopia.contract.kept.KeptFile
import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.world.MossHollow
import org.junit.jupiter.api.Test

/**
 * Who may do what: everything in the contract, and some addresses that aren't in it, asked for by everybody there is.
 *
 * What is sent is empty, so somebody who is let in often gets a 400 or a 404. That is enough to see that they were let
 * in.
 */
class AccessTest {

    @Test
    fun `where everybody has to sign in`() {
        TestServer().use { server ->
            KeptFile("access").compare(table(server))
        }
    }

    @Test
    fun `where anybody can read the cards`() {
        TestServer(settings = mapOf("KORTOPIA_PUBLIC_CATALOG" to "true")).use { server ->
            KeptFile("access-public-catalog").compare(table(server))
        }
    }

    private fun table(server: TestServer): String {
        val deliverer = server.newDeliverer()
        MossHollow.deliverCards(deliverer)
        server.newUser("anna")
        val clients = Caller.entries.associateWithTo(mutableMapOf()) { client(server, deliverer, it) }
        val requests = ContractDocument.operations.map { "${it.method} /api/v1${it.path}" } + NOT_IN_THE_CONTRACT
        return AccessTable.write(
            requests.associateWith { request ->
                Caller.entries.map { caller ->
                    val answer = ask(clients.getValue(caller), request)
                    // Some requests end the session.
                    val isOver = caller.hasSession && clients.getValue(caller).get("/me").status == 401
                    if (isOver) {
                        clients[caller] = client(server, deliverer, caller)
                    }
                    cell(answer)
                }
            },
        )
    }

    private fun client(
        server: TestServer,
        deliverer: Client,
        caller: Caller,
    ): Client =
        when (caller) {
            Caller.NOBODY -> server.anonymous()
            Caller.WRONG_KEY -> server.anonymous().withKey("kps_" + "x".repeat(43))
            Caller.USER -> server.anonymous().signIn("anna", TestServer.PASSWORD, "phone")
            Caller.ADMINISTRATOR -> server.administrator()
            Caller.SYNC_KEY -> deliverer
        }

    private fun ask(
        client: Client,
        request: String,
    ): Answer {
        val (method, path) = request.split(' ')
        val address = EXAMPLES.entries.fold(path) { filled, (name, example) -> filled.replace("{$name}", example) }
        if (method in setOf("POST", "PUT", "PATCH")) {
            return client.send(method, address, "{}".toByteArray(), "Content-Type" to "application/json")
        }
        return client.send(method, address)
    }

    private fun cell(answer: Answer): String {
        val isJson = answer.header("Content-Type").orEmpty().contains("json") && answer.body.isNotEmpty()
        val code = if (isJson && answer.status >= 400) answer.json.get("code")?.asString() else null
        return listOfNotNull(answer.status.toString(), code).joinToString(" ")
    }

    private companion object {

        val EXAMPLES = mapOf(
            "language" to "en",
            "set" to "moss1",
            "card" to "moss1-001",
            "size" to "small",
            "provider" to "main",
            "user" to "nobody",
            "session" to "none",
            "identity" to "none",
            "key" to "none",
        )

        val NOT_IN_THE_CONTRACT = listOf(
            "HEAD /api/v1/server",
            "HEAD /api/v1/cards/en/moss1-001",
            "OPTIONS /api/v1/me",
            "POST /api/v1/server",
            "DELETE /api/v1/sets",
            "PUT /api/v1/cards/en/moss1-001",
            "GET /api/v1/auth/sign-in",
            "GET /api/v1/auth/nothing",
            "GET /api/v1/me/nothing",
            "GET /api/v1/cards",
            "GET /api/v1/cards/en",
            "GET /api/v1/sets/en/moss1/",
            "GET /api/v1/admin/nothing",
            "GET /api/v1/ingest/nothing",
            "GET /api/v1/nothing",
            "GET /api/v1",
            "GET /api/v2/server",
            "GET /",
            "GET /error",
            "GET /backoffice",
            "GET /backoffice/sign-in",
            "GET /actuator",
            "GET /actuator/health",
            "GET /actuator/env",
            "GET /favicon.ico",
        )
    }
}
