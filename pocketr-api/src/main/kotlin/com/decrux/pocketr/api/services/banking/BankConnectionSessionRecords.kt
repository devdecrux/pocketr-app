package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.banking.BankProviderId
import java.io.Serializable
import java.util.UUID

/** Pending authorization stored in the HttpSession until the bank redirects the user back. */
internal data class PendingBankAuth(
    val state: String,
    val provider: BankProviderId,
    val bankName: String,
    val bankCountry: String,
    val connectionId: UUID?,
) : Serializable

/**
 * The bank accounts last shown to the user for pairing, so that saving needs no second request to the bank.
 * Their uids belong to the provider session [sessionId] only.
 */
internal data class BankAccountsToPair(
    val connectionId: UUID,
    val sessionId: String,
    val accounts: ArrayList<BankAccountToPair>,
) : Serializable

internal data class BankAccountToPair(
    val uid: String,
    val key: String,
    val currency: String,
) : Serializable
