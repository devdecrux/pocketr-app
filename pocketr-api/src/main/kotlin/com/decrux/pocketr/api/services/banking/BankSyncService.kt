package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.dtos.BankSyncResultDto
import com.decrux.pocketr.api.services.banking.provider.PsuHeaders
import java.time.LocalDate

interface BankSyncService {
    /** Scheduled sync of every user's accounts for one calendar day; no PSU headers. */
    fun syncAll(day: LocalDate)

    /** User-initiated sync of the caller's accounts only, from [dateFrom] to [dateTo], both included. */
    fun syncUser(
        user: User,
        dateFrom: LocalDate,
        dateTo: LocalDate,
        psu: PsuHeaders,
    ): BankSyncResultDto
}
