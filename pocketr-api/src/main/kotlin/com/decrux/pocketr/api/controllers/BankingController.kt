package com.decrux.pocketr.api.controllers

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.dtos.ApproveInboxItemsDto
import com.decrux.pocketr.api.entities.dtos.BankAccountChoicesDto
import com.decrux.pocketr.api.entities.dtos.BankAuthUrlDto
import com.decrux.pocketr.api.entities.dtos.BankCallbackDto
import com.decrux.pocketr.api.entities.dtos.BankConnectionDto
import com.decrux.pocketr.api.entities.dtos.BankDto
import com.decrux.pocketr.api.entities.dtos.BankProviderDto
import com.decrux.pocketr.api.entities.dtos.BankSyncLogEntryDto
import com.decrux.pocketr.api.entities.dtos.BankSyncResultDto
import com.decrux.pocketr.api.entities.dtos.InboxItemDto
import com.decrux.pocketr.api.entities.dtos.InboxItemIdsDto
import com.decrux.pocketr.api.entities.dtos.LinkInboxItemDto
import com.decrux.pocketr.api.entities.dtos.PagedDto
import com.decrux.pocketr.api.entities.dtos.PairBankAccountsDto
import com.decrux.pocketr.api.entities.dtos.StartBankConnectionDto
import com.decrux.pocketr.api.entities.dtos.SyncBankAccountsDto
import com.decrux.pocketr.api.entities.dtos.UpdateBankProviderDto
import com.decrux.pocketr.api.services.banking.BankSyncService
import com.decrux.pocketr.api.services.banking.ManageBankConnections
import com.decrux.pocketr.api.services.banking.ManageBankProviders
import com.decrux.pocketr.api.services.banking.ManageBankSyncLog
import com.decrux.pocketr.api.services.banking.ManageImportInbox
import com.decrux.pocketr.api.services.banking.provider.PsuHeaders
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpSession
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api/v1/banking")
class BankingController(
    private val manageBankProviders: ManageBankProviders,
    private val manageBankConnections: ManageBankConnections,
    private val bankSyncService: BankSyncService,
    private val manageBankSyncLog: ManageBankSyncLog,
    private val manageImportInbox: ManageImportInbox,
) {
    @GetMapping("/providers")
    fun listProviders(
        @AuthenticationPrincipal user: User,
    ): List<BankProviderDto> = manageBankProviders.list(user)

    @PutMapping("/providers/{provider}")
    fun updateProvider(
        @PathVariable provider: String,
        @RequestBody dto: UpdateBankProviderDto,
        @AuthenticationPrincipal user: User,
    ): BankProviderDto = manageBankProviders.update(provider, dto, user)

    @DeleteMapping("/providers/{provider}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteProvider(
        @PathVariable provider: String,
        @AuthenticationPrincipal user: User,
    ) {
        manageBankProviders.delete(provider, user)
    }

    @GetMapping("/countries")
    fun listCountries(
        @RequestParam provider: String,
        @AuthenticationPrincipal user: User,
    ): List<String> = manageBankConnections.listCountries(provider, user)

    @GetMapping("/banks")
    fun listBanks(
        @RequestParam provider: String,
        @RequestParam country: String,
        @AuthenticationPrincipal user: User,
    ): List<BankDto> = manageBankConnections.listBanks(provider, country, user)

    @GetMapping("/connections")
    fun listConnections(
        @AuthenticationPrincipal user: User,
    ): List<BankConnectionDto> = manageBankConnections.listConnections(user)

    @PostMapping("/connections")
    fun startConnection(
        @RequestBody dto: StartBankConnectionDto,
        @AuthenticationPrincipal user: User,
        session: HttpSession,
    ): BankAuthUrlDto = manageBankConnections.startConnection(dto, user, session)

    @PostMapping("/connections/{id}/reconnect")
    fun startReconnect(
        @PathVariable id: UUID,
        @AuthenticationPrincipal user: User,
        session: HttpSession,
    ): BankAuthUrlDto = manageBankConnections.startReconnect(id, user, session)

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
        @RequestBody dto: PairBankAccountsDto,
        @AuthenticationPrincipal user: User,
        session: HttpSession,
    ): BankConnectionDto = manageBankConnections.pairAccounts(id, dto, user, session)

    @DeleteMapping("/connections/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun disconnect(
        @PathVariable id: UUID,
        @AuthenticationPrincipal user: User,
    ) {
        manageBankConnections.disconnect(id, user)
    }

    @PostMapping("/sync")
    fun sync(
        @RequestBody dto: SyncBankAccountsDto,
        @AuthenticationPrincipal user: User,
        request: HttpServletRequest,
    ): BankSyncResultDto = bankSyncService.syncUser(user, dto.dateFrom, dto.dateTo, request.toPsuHeaders())

    @GetMapping("/sync-log")
    fun listSyncLog(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "15") size: Int,
        @AuthenticationPrincipal user: User,
    ): PagedDto<BankSyncLogEntryDto> = manageBankSyncLog.list(user, page, size)

    @DeleteMapping("/sync-log/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun deleteSyncLogEntry(
        @PathVariable id: UUID,
        @AuthenticationPrincipal user: User,
    ) {
        manageBankSyncLog.delete(id, user)
    }

    @GetMapping("/inbox")
    fun listInbox(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "15") size: Int,
        @AuthenticationPrincipal user: User,
    ): PagedDto<InboxItemDto> = manageImportInbox.listInbox(user, page, size)

    @PostMapping("/inbox/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun approveInboxItems(
        @RequestBody dto: ApproveInboxItemsDto,
        @AuthenticationPrincipal user: User,
    ) {
        manageImportInbox.approve(dto, user)
    }

    @PostMapping("/inbox/{id}/link")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun linkInboxItem(
        @PathVariable id: UUID,
        @RequestBody dto: LinkInboxItemDto,
        @AuthenticationPrincipal user: User,
    ) {
        manageImportInbox.link(id, dto, user)
    }

    @PostMapping("/inbox/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun rejectInboxItems(
        @RequestBody dto: InboxItemIdsDto,
        @AuthenticationPrincipal user: User,
    ) {
        manageImportInbox.reject(dto, user)
    }

    private fun HttpServletRequest.toPsuHeaders() =
        PsuHeaders(
            ipAddress = remoteAddr,
            userAgent = getHeader(HttpHeaders.USER_AGENT),
            accept = getHeader(HttpHeaders.ACCEPT),
            acceptLanguage = getHeader(HttpHeaders.ACCEPT_LANGUAGE),
            acceptEncoding = getHeader(HttpHeaders.ACCEPT_ENCODING),
        )
}
