package com.decrux.pocketr.api.entities.dtos

import java.util.UUID

/** Exactly one of [accountId] (existing account) or [newAccountName] (create account) must be set. */
data class PairBankAccountDto(
    val providerAccountUid: String,
    val accountId: UUID? = null,
    val newAccountName: String? = null,
)
