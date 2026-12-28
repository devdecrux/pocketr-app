package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.dtos.BankSyncLogEntryDto
import com.decrux.pocketr.api.entities.dtos.PagedDto
import java.util.UUID

interface ManageBankSyncLog {
    /**
     * Lists one page (zero-based) of the user's own entries, newest first (id ascending as tie-break).
     * A negative [page] or a [size] outside 1..100 is a bad request.
     */
    fun list(
        user: User,
        page: Int,
        size: Int,
    ): PagedDto<BankSyncLogEntryDto>

    /** Deletes one of the user's own entries. A later sync adds it again when its date range covers the transaction. */
    fun delete(
        id: UUID,
        user: User,
    )
}
