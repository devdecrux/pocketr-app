package com.decrux.pocketr.api.controllers

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.dtos.BankSyncLogEntryDto
import com.decrux.pocketr.api.entities.dtos.BankSyncResultDto
import com.decrux.pocketr.api.entities.dtos.PagedDto
import com.decrux.pocketr.api.entities.dtos.SyncBankAccountsDto
import com.decrux.pocketr.api.services.banking.BankSyncService
import com.decrux.pocketr.api.services.banking.ManageBankSyncLog
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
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
class BankSyncController(
    private val bankSyncService: BankSyncService,
    private val manageBankSyncLog: ManageBankSyncLog,
) {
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
}
