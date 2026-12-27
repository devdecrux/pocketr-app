package com.decrux.pocketr.api.exceptions

import com.decrux.pocketr.api.services.banking.provider.BankProviderErrorCode
import com.decrux.pocketr.api.services.banking.provider.BankProviderException
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.SpringBootConfiguration
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.http.HttpStatus
import org.springframework.test.web.servlet.client.RestTestClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

/** Runs on a real server: MockMvc does not produce the final response of an exception that no handler answers. */
@SpringBootTest(
    classes = [CustomExceptionHandlerTest.TestApplication::class],
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
)
@DisplayName("CustomExceptionHandler")
class CustomExceptionHandlerTest(
    @param:Value("\${local.server.port}") private val port: Int,
) {
    @Test
    @DisplayName("answers client errors with their status and message")
    fun answersClientErrorsWithStatusAndMessage() {
        assertError("/bad-request", HttpStatus.BAD_REQUEST, "Invalid payload")
        assertError("/forbidden", HttpStatus.FORBIDDEN, "Not the owner")
        assertError("/not-found", HttpStatus.NOT_FOUND, "Account not found")
        assertError("/conflict", HttpStatus.CONFLICT, "Category already exists")
    }

    @Test
    @DisplayName("answers a bank provider failure with 503 and without the provider's own message")
    fun answersBankProviderFailureWithServiceUnavailable() {
        assertError(
            "/bank-provider",
            HttpStatus.SERVICE_UNAVAILABLE,
            "The bank provider is unavailable or rejected the request. Check its setup, or try again later",
        )
    }

    @Test
    @DisplayName("keeps an unexpected error a 500 without its message")
    fun hidesMessageOfUnexpectedError() {
        get("/unexpected")
            .expectStatus()
            .isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR)
            .expectBody()
            .jsonPath("$.message")
            .doesNotExist()
    }

    private fun assertError(
        path: String,
        status: HttpStatus,
        message: String,
    ) {
        get(path)
            .expectStatus()
            .isEqualTo(status)
            .expectBody()
            .jsonPath("$.message")
            .isEqualTo(message)
    }

    private fun get(path: String): RestTestClient.ResponseSpec =
        RestTestClient
            .bindToServer()
            .baseUrl("http://localhost:$port")
            .build()
            .get()
            .uri(path)
            .exchange()

    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = [DataSourceAutoConfiguration::class, ServletWebSecurityAutoConfiguration::class])
    @Import(CustomExceptionHandler::class, FailingController::class)
    class TestApplication

    @RestController
    class FailingController {
        @GetMapping("/bad-request")
        fun badRequest(): Nothing = throw BadRequestException("Invalid payload")

        @GetMapping("/forbidden")
        fun forbidden(): Nothing = throw ForbiddenException("Not the owner")

        @GetMapping("/not-found")
        fun notFound(): Nothing = throw NotFoundException("Account not found")

        @GetMapping("/conflict")
        fun conflict(): Nothing = throw ResponseStatusException(HttpStatus.CONFLICT, "Category already exists")

        @GetMapping("/bank-provider")
        fun bankProvider(): Nothing = throw BankProviderException(BankProviderErrorCode.OTHER, "Internal detail")

        // Plain, not a BadRequestException: `require` and library code throw it for server bugs too.
        @GetMapping("/unexpected")
        fun unexpected(): Nothing = throw IllegalArgumentException("Internal detail")
    }
}
