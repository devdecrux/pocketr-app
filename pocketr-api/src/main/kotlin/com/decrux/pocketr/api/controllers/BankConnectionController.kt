package com.decrux.pocketr.api.controllers

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.banking.BankProviderId
import com.decrux.pocketr.api.entities.dtos.BankAccountChoicesDto
import com.decrux.pocketr.api.entities.dtos.BankCallbackDto
import com.decrux.pocketr.api.entities.dtos.BankConnectionDto
import com.decrux.pocketr.api.entities.dtos.BankDto
import com.decrux.pocketr.api.entities.dtos.InitiateBankConnectionDto
import com.decrux.pocketr.api.entities.dtos.PairBankAccountDto
import com.decrux.pocketr.api.services.banking.ManageBankConnections
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpSession
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api/v1/banking")
class BankConnectionController(
    private val manageBankConnections: ManageBankConnections,
) {
    @GetMapping("/banks")
    fun listBanks(
        @RequestParam provider: BankProviderId,
        @RequestParam country: String,
        @AuthenticationPrincipal user: User,
    ): List<BankDto> = manageBankConnections.listBanks(provider, country, user)

    @GetMapping("/connections")
    fun listConnections(
        @AuthenticationPrincipal user: User,
    ): List<BankConnectionDto> = manageBankConnections.listConnections(user)

    @PostMapping("/connections", produces = [MediaType.TEXT_PLAIN_VALUE])
    fun initiateConnection(
        @RequestBody dto: InitiateBankConnectionDto,
        @AuthenticationPrincipal user: User,
        session: HttpSession,
    ): String = manageBankConnections.initiateConnection(dto, user, session)

    @PostMapping("/connections/{id}/reconnect", produces = [MediaType.TEXT_PLAIN_VALUE])
    fun initiateReconnect(
        @PathVariable id: UUID,
        @AuthenticationPrincipal user: User,
        session: HttpSession,
    ): String = manageBankConnections.initiateReconnect(id, user, session)

    @PostMapping("/callback")
    fun completeCallback(
        @RequestBody dto: BankCallbackDto,
        @AuthenticationPrincipal user: User,
        session: HttpSession,
    ): BankAccountChoicesDto = manageBankConnections.completeCallback(dto, user, session)

    @GetMapping("/connections/{id}/accounts")
    fun listAccounts(
        @PathVariable id: UUID,
        @AuthenticationPrincipal user: User,
        session: HttpSession,
        request: HttpServletRequest,
    ): BankAccountChoicesDto = manageBankConnections.listAccounts(id, user, session, request.toPsuHeaders())

    @PatchMapping("/connections/{id}/accounts")
    fun pairAccounts(
        @PathVariable id: UUID,
        @RequestBody pairings: List<PairBankAccountDto>,
        @AuthenticationPrincipal user: User,
        session: HttpSession,
    ): BankConnectionDto = manageBankConnections.pairAccounts(id, pairings, user, session)

    @DeleteMapping("/connections/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun disconnect(
        @PathVariable id: UUID,
        @AuthenticationPrincipal user: User,
    ) {
        manageBankConnections.disconnect(id, user)
    }
}
