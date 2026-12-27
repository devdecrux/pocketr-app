package com.decrux.pocketr.api.entities.dtos

import java.time.Instant
import java.util.UUID

data class BankConnectionDto(
    val id: UUID,
    val provider: String,
    val bankName: String,
    val bankCountry: String,
    val validUntil: Instant,
    val expired: Boolean,
    val accounts: List<BankConnectionAccountDto>,
)
