package com.decrux.pocketr.api.entities.dtos

import java.util.UUID

data class BankAccountChoicesDto(
    val connectionId: UUID,
    val bankName: String,
    val accounts: List<BankAccountChoiceDto>,
    /** Pocketr accounts already paired through the user's other connections. */
    val takenAccountIds: List<UUID>,
)
