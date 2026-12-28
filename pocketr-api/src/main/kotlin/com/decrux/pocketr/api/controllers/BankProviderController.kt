package com.decrux.pocketr.api.controllers

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.banking.BankProviderId
import com.decrux.pocketr.api.entities.dtos.BankProviderDto
import com.decrux.pocketr.api.entities.dtos.UpdateBankProviderDto
import com.decrux.pocketr.api.services.banking.ManageBankProviders
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/banking/providers")
class BankProviderController(
    private val manageBankProviders: ManageBankProviders,
) {
    @GetMapping
    fun listProviders(
        @AuthenticationPrincipal user: User,
    ): List<BankProviderDto> = manageBankProviders.list(user)

    @PutMapping("/{provider}")
    fun updateProvider(
        @PathVariable provider: BankProviderId,
        @RequestBody dto: UpdateBankProviderDto,
        @AuthenticationPrincipal user: User,
    ): BankProviderDto = manageBankProviders.update(provider, dto, user)

    @DeleteMapping("/{provider}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteProvider(
        @PathVariable provider: BankProviderId,
        @AuthenticationPrincipal user: User,
    ) {
        manageBankProviders.delete(provider, user)
    }
}
