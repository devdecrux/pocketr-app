package com.decrux.pocketr.api.entities.dtos

import java.util.UUID

/**
 * A bank account the user can import from. [accountId] is the active Pocketr account it is paired with, if any.
 * [unavailable]: the bank did not return this paired account, so [name] and [currency] are those of the Pocketr account.
 */
data class BankAccountChoiceDto(
    val uid: String,
    val name: String?,
    val currency: String,
    val maskedIdentifier: String?,
    val accountId: UUID?,
    val unavailable: Boolean = false,
)
