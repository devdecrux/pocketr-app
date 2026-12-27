package com.decrux.pocketr.api.entities.dtos

import java.time.LocalDate
import java.util.UUID

data class InboxItemDto(
    val id: UUID,
    val accountId: UUID,
    val accountName: String,
    val bookingDate: LocalDate,
    /** Signed minor units: negative = money out. */
    val amountMinor: Long,
    val currency: String,
    val description: String,
    val match: InboxMatchDto?,
)
