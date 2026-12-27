package com.decrux.pocketr.api.entities.dtos

/** [settings] holds the provider's public settings only; secrets are never returned to the browser. */
data class BankProviderDto(
    val provider: String,
    val configured: Boolean,
    val settings: Map<String, String> = emptyMap(),
)
