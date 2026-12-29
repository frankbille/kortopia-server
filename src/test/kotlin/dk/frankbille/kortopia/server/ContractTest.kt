package dk.frankbille.kortopia.server

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping

class ContractTest {

    @Test
    fun `the server has exactly the addresses that are written down`() {
        val mappings =
            Server.shared.context.getBean(
                "requestMappingHandlerMapping",
                RequestMappingHandlerMapping::class.java,
            )
        val served =
            mappings.handlerMethods.keys
                .flatMap { info ->
                    info.pathPatternsCondition!!.patternValues.filter { it.startsWith("/api/v1") }.flatMap { path ->
                        info.methodsCondition.methods.map { Contract.Operation(it.name, path.removePrefix("/api/v1")) }
                    }
                }.toSet()

        assertThat(served).isEqualTo(Contract.operations)
    }

    @Test
    fun `says what it is without signing in`() {
        val server = Server.shared.anonymous().get("/server")
        assertThat(server.status).isEqualTo(200)
        assertThat(server["apiVersion"].asInt()).isEqualTo(1)
        assertThat(server["signUp"].asBoolean()).isFalse()
        assertThat(server["publicCatalog"].asBoolean()).isFalse()
    }

    @Test
    fun `an app that is out can read an answer with more fields`() {
        assertThat(Contract.closedAnswers()).isEmpty()
    }
}
