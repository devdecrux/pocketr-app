package com.decrux.pocketr.api.services.banking.provider

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

data class ProviderBank(
    val name: String,
    val country: String,
    val maximumConsentValiditySeconds: Long?,
)

data class ProviderSession(
    val sessionId: String,
    val validUntil: Instant,
    val accounts: List<ProviderAccount>,
)

/**
 * [uid] is valid for one session only; [key] stays the same across sessions and must never be logged.
 * [maskedIdentifier] is derived (e.g. "•••• 1234" from an IBAN) and must never be stored.
 */
data class ProviderAccount(
    val uid: String,
    val key: String,
    val name: String?,
    val currency: String,
    val maskedIdentifier: String?,
)

/** The accounts of a session. [failedUids] are those whose details the bank did not return. */
data class ProviderAccounts(
    val accounts: List<ProviderAccount>,
    val failedUids: Set<String> = emptySet(),
)

/**
 * What the bank did not send in a usable form is null. [externalRef] is the bank's own reference. [amount] is signed:
 * negative means money out. [counterparty] only helps the user to recognise a transaction that was not imported.
 */
data class ProviderTransaction(
    val externalRef: String?,
    val bookingDate: LocalDate?,
    val valueDate: LocalDate?,
    val amount: BigDecimal?,
    val currency: String?,
    val description: String,
    val counterparty: String?,
)

/** End-user (PSU) request headers forwarded to the provider for user-initiated syncs. */
data class PsuHeaders(
    val ipAddress: String?,
    val userAgent: String?,
    val accept: String?,
    val acceptLanguage: String?,
    val acceptEncoding: String?,
)
