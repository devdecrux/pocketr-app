package com.decrux.pocketr.api.controllers

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.dtos.AssignInboxItemDto
import com.decrux.pocketr.api.entities.dtos.InboxItemDto
import com.decrux.pocketr.api.entities.dtos.LinkInboxItemDto
import com.decrux.pocketr.api.entities.dtos.PagedDto
import com.decrux.pocketr.api.services.banking.ManageImportInbox
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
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
@RequestMapping("/api/v1/banking/inbox")
class ImportInboxController(
    private val manageImportInbox: ManageImportInbox,
) {
    @GetMapping
    fun listInbox(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "15") size: Int,
        @AuthenticationPrincipal user: User,
    ): PagedDto<InboxItemDto> = manageImportInbox.listInbox(user, page, size)

    @PostMapping("/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun approveInboxItems(
        @RequestBody items: List<AssignInboxItemDto>,
        @AuthenticationPrincipal user: User,
    ) {
        manageImportInbox.approve(items, user)
    }

    @PostMapping("/{id}/link")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun linkInboxItem(
        @PathVariable id: UUID,
        @RequestBody dto: LinkInboxItemDto,
        @AuthenticationPrincipal user: User,
    ) {
        manageImportInbox.link(id, dto, user)
    }

    @PostMapping("/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun rejectInboxItems(
        @RequestBody ids: List<UUID>,
        @AuthenticationPrincipal user: User,
    ) {
        manageImportInbox.reject(ids, user)
    }
}
