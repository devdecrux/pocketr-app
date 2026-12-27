package com.decrux.pocketr.api.entities.dtos

import java.time.LocalDate

/** Both days are included. */
data class SyncBankAccountsDto(
    val dateFrom: LocalDate,
    val dateTo: LocalDate,
)
