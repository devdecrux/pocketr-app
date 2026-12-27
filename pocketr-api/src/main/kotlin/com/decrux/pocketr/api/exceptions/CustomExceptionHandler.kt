package com.decrux.pocketr.api.exceptions

import com.decrux.pocketr.api.entities.dtos.ErrorDto
import com.decrux.pocketr.api.services.banking.provider.BankProviderException
import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.server.ResponseStatusException

/**
 * Sends the message of the exceptions this app throws for the client. Only those: any other exception, including a plain
 * `IllegalArgumentException` or `NoSuchElementException`, is a server error whose message must not leave the server.
 * Spring Security answers its own access-denied and authentication exceptions.
 */
@RestControllerAdvice
class CustomExceptionHandler {
    @ExceptionHandler(BadRequestException::class)
    fun handleBadRequestException(ex: BadRequestException): ResponseEntity<ErrorDto> = respond(HttpStatus.BAD_REQUEST, ex.message)

    @ExceptionHandler(ForbiddenException::class)
    fun handleForbiddenException(ex: ForbiddenException): ResponseEntity<ErrorDto> = respond(HttpStatus.FORBIDDEN, ex.message)

    @ExceptionHandler(NotFoundException::class)
    fun handleNotFoundException(ex: NotFoundException): ResponseEntity<ErrorDto> = respond(HttpStatus.NOT_FOUND, ex.message)

    @ExceptionHandler(ResponseStatusException::class)
    fun handleResponseStatusException(ex: ResponseStatusException): ResponseEntity<ErrorDto> = respond(ex.statusCode, ex.reason, ex.headers)

    /** The provider failed, not this app. Its own message stays in the log. */
    @ExceptionHandler(BankProviderException::class)
    fun handleBankProviderException(ex: BankProviderException): ResponseEntity<ErrorDto> {
        logger.warn("Bank provider request failed", ex)
        return respond(
            HttpStatus.SERVICE_UNAVAILABLE,
            "The bank provider is unavailable or rejected the request. Check its setup, or try again later",
        )
    }

    private fun respond(
        status: HttpStatusCode,
        message: String?,
        headers: HttpHeaders = HttpHeaders.EMPTY,
    ): ResponseEntity<ErrorDto> =
        ResponseEntity
            .status(status)
            .headers(headers)
            // Fixed, so a request that does not accept JSON still gets this status.
            .contentType(MediaType.APPLICATION_JSON)
            .body(ErrorDto(status.value(), HttpStatus.resolve(status.value())?.reasonPhrase, message))

    companion object {
        private val logger = LoggerFactory.getLogger(CustomExceptionHandler::class.java)
    }
}
