package com.decrux.pocketr.api.entities.dtos

data class StartBankConnectionDto(
    val provider: String,
    val bankName: String,
    val bankCountry: String,
)
