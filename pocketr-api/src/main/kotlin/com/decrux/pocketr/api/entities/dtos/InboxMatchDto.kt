package com.decrux.pocketr.api.entities.dtos

import java.time.LocalDate
import java.util.UUID

data class InboxMatchDto(
    val ledgerTxnId: UUID,
    val txnDate: LocalDate,
    val description: String,
)
