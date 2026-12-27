package com.decrux.pocketr.api.services.banking.provider.enablebanking

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty

@JsonIgnoreProperties(ignoreUnknown = true)
internal data class EBASPSPsResponse(
    val aspsps: List<EBASPSP> = emptyList(),
)

@JsonIgnoreProperties(ignoreUnknown = true)
internal data class EBASPSP(
    val name: String? = null,
    val country: String? = null,
    @JsonProperty("maximum_consent_validity")
    val maximumConsentValidity: Long? = null,
)

/** Pocketr connects personal bank logins only, so it also lists only the banks that offer one. */
internal const val PERSONAL_PSU_TYPE = "personal"

internal data class EBAuthRequest(
    val access: EBAccess,
    val aspsp: EBASPSPRef,
    val state: String,
    @JsonProperty("redirect_url")
    val redirectUrl: String,
    @JsonProperty("psu_type")
    val psuType: String = PERSONAL_PSU_TYPE,
)

internal data class EBAccess(
    @JsonProperty("valid_until")
    val validUntil: String,
)

internal data class EBASPSPRef(
    val name: String,
    val country: String,
)

@JsonIgnoreProperties(ignoreUnknown = true)
internal data class EBAuthResponse(
    val url: String? = null,
)

internal data class EBSessionRequest(
    val code: String,
)

@JsonIgnoreProperties(ignoreUnknown = true)
internal data class EBSessionResponse(
    @JsonProperty("session_id")
    val sessionId: String? = null,
    val accounts: List<EBAccount> = emptyList(),
    val access: EBSessionAccess? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
internal data class EBSessionInfo(
    val status: String? = null,
    @JsonProperty("accounts_data")
    val accountsData: List<EBSessionAccount> = emptyList(),
)

@JsonIgnoreProperties(ignoreUnknown = true)
internal data class EBSessionAccount(
    val uid: String,
    @JsonProperty("identification_hash")
    val identificationHash: String? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
internal data class EBSessionAccess(
    @JsonProperty("valid_until")
    val validUntil: String? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
internal data class EBAccount(
    val uid: String? = null,
    @JsonProperty("identification_hash")
    val identificationHash: String? = null,
    @JsonProperty("account_id")
    val accountId: EBAccountId? = null,
    val name: String? = null,
    val product: String? = null,
    val currency: String? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
internal data class EBAccountId(
    val iban: String? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
internal data class EBTransactionsResponse(
    val transactions: List<EBTransaction> = emptyList(),
    @JsonProperty("continuation_key")
    val continuationKey: String? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
internal data class EBTransaction(
    @JsonProperty("entry_reference")
    val entryReference: String? = null,
    @JsonProperty("transaction_amount")
    val transactionAmount: EBAmount? = null,
    @JsonProperty("credit_debit_indicator")
    val creditDebitIndicator: String? = null,
    val status: String? = null,
    @JsonProperty("booking_date")
    val bookingDate: String? = null,
    @JsonProperty("value_date")
    val valueDate: String? = null,
    @JsonProperty("transaction_date")
    val transactionDate: String? = null,
    @JsonProperty("remittance_information")
    val remittanceInformation: List<String>? = null,
    val creditor: EBParty? = null,
    val debtor: EBParty? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
internal data class EBParty(
    val name: String? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
internal data class EBAmount(
    val amount: String? = null,
    val currency: String? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
internal data class EBErrorResponse(
    val error: String? = null,
    val message: String? = null,
    val detail: Any? = null,
)
