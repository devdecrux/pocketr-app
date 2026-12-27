package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.dtos.ApproveInboxItemsDto
import com.decrux.pocketr.api.entities.dtos.InboxItemDto
import com.decrux.pocketr.api.entities.dtos.InboxItemIdsDto
import com.decrux.pocketr.api.entities.dtos.LinkInboxItemDto
import com.decrux.pocketr.api.entities.dtos.PagedDto
import java.util.UUID

interface ManageImportInbox {
    /**
     * Lists one page (zero-based) of the user's own drafts, newest booking date first (id ascending as tie-break).
     * Match candidates are computed for the returned page only.
     * A negative [page] or a [size] outside 1..100 is a bad request.
     */
    fun listInbox(
        user: User,
        page: Int,
        size: Int,
    ): PagedDto<InboxItemDto>

    /** Posts up to 100 drafts, all or nothing. Duplicate ids are a bad request. */
    fun approve(
        dto: ApproveInboxItemsDto,
        user: User,
    )

    /** Links the draft to a ledger transaction that meets the same rules as the suggested match. */
    fun link(
        id: UUID,
        dto: LinkInboxItemDto,
        user: User,
    )

    /**
     * Deletes up to 100 drafts; duplicate ids are a bad request. A later sync brings a rejected bank transaction back
     * when its date range covers it.
     */
    fun reject(
        dto: InboxItemIdsDto,
        user: User,
    )
}
