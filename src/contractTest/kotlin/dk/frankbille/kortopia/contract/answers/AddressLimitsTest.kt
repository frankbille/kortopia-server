package dk.frankbille.kortopia.contract.answers

import dk.frankbille.kortopia.contract.server.TestServer
import dk.frankbille.kortopia.contract.together.AtTheSameTime
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

/** Who shares attempts at signing in with whom, when a proxy says which address somebody has. */
class AddressLimitsTest {

    private val server = TestServer(
        settings = mapOf("KORTOPIA_TRUST_PROXY" to "true"),
    )

    @AfterAll
    fun stop() {
        server.close()
    }

    @Nested
    inner class WhatAnAddressIs {

        @Test
        fun `it is the one that the proxy saw, and not what somebody wrote before it`() {
            for (number in 1..10) {
                assertThat(wrong("198.51.100.$number, 203.0.113.1", "asger")).isEqualTo(401)
            }

            assertThat(wrong("198.51.100.11, 203.0.113.1", "asger")).isEqualTo(429)
            assertThat(wrong("198.51.100.11, 203.0.113.2", "asger")).isEqualTo(401)
        }

        @Test
        fun `a home with IPv6 is one address`() {
            for (number in 1..10) {
                assertThat(wrong("2001:db8::$number", "balder")).isEqualTo(401)
            }

            assertThat(wrong("2001:db8::ffff:1", "balder")).isEqualTo(429)
            assertThat(wrong("2001:db8:0:1::1", "balder")).isEqualTo(401)
        }
    }

    @Nested
    inner class GuessingWidely {

        @Test
        fun `an address can only try 50 times, whoever it tries`() {
            val answers = AtTheSameTime.times(50) { wrong("203.0.113.10", "nobody$it") }

            assertThat(answers).containsOnly(401)

            assertThat(wrong("203.0.113.10", "nobody51")).isEqualTo(429)
            assertThat(wrong("203.0.113.11", "nobody51")).isEqualTo(401)
        }

        @Test
        fun `a user can only be tried 100 times in an hour, but gets in where they have been before`() {
            server.newUser("mette")
            assertThat(right("203.0.113.20", "mette")).isEqualTo(200)

            // From 10 addresses, as each can only try 10 times.
            val answers = AtTheSameTime.times(100) { wrong("203.0.113.${30 + it % 10}", "mette") }

            assertThat(answers).containsOnly(401)

            assertThat(right("203.0.113.50", "mette")).isEqualTo(429)
            assertThat(right("203.0.113.20", "mette")).isEqualTo(200)
        }
    }

    private fun wrong(
        address: String,
        login: String,
    ): Int =
        status(address, login, "not the password at all")

    private fun right(
        address: String,
        login: String,
    ): Int =
        status(address, login, TestServer.PASSWORD)

    private fun status(
        address: String,
        login: String,
        password: String,
    ): Int {
        val somebody = server.anonymous().with("X-Forwarded-For", address)
        return somebody
            .post("/auth/sign-in", mapOf("login" to login, "password" to password, "device" to "Phone"))
            .status
    }
}
