package com.decrux.pocketr.api.entities.dtos

import com.decrux.pocketr.api.entities.db.banking.BankProviderId

/** [settings] never contains secrets: they are not returned to the browser. */
data class BankProviderDto(
    val provider: BankProviderId,
    val configured: Boolean,
    val settings: Map<String, String> = emptyMap(),
)
