package com.decrux.pocketr.api.services.banking

import java.io.Serializable
import java.util.UUID

/** Pending authorization stored in the HttpSession between "start" and the bank redirect callback. */
internal data class PendingBankAuth(
    val state: String,
    val provider: String,
    val bankName: String,
    val bankCountry: String,
    val connectionId: UUID?,
) : Serializable

/**
 * The bank accounts last shown to the user for pairing, so that saving needs no second request to the bank.
 * Their uids belong to the provider session [sessionId] only.
 */
internal data class OfferedBankAccounts(
    val connectionId: UUID,
    val sessionId: String,
    val accounts: ArrayList<OfferedBankAccount>,
) : Serializable

internal data class OfferedBankAccount(
    val uid: String,
    val key: String,
    val currency: String,
) : Serializable
