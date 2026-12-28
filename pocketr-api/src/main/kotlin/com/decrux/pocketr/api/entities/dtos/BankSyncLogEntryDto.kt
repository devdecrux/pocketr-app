package com.decrux.pocketr.api.entities.dtos

import com.decrux.pocketr.api.entities.db.banking.BankTxnSyncLogReason
import com.decrux.pocketr.api.entities.db.banking.BankTxnSyncLogType
import java.time.Instant
import java.util.UUID

data class BankSyncLogEntryDto(
    val id: UUID,
    val type: BankTxnSyncLogType,
    val reason: BankTxnSyncLogReason,
    val bankName: String,
    val data: Map<String, String>,
    val createdAt: Instant,
)
