package com.decrux.pocketr.api.entities.dtos

import com.decrux.pocketr.api.entities.db.banking.BankProviderId

data class InitiateBankConnectionDto(
    val provider: BankProviderId,
    val bankName: String,
    val bankCountry: String,
)
