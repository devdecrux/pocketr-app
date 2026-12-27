package com.decrux.pocketr.api.services.banking.provider

import java.time.Instant
import java.time.LocalDate

/**
 * Seam between the banking services and an open-banking aggregator. Every call acts with the caller's own
 * provider settings (a flat string map whose keys the provider defines, e.g. an application id and a private
 * key). Failures are reported as [BankProviderException].
 */
interface BankDataProvider {
    /** Stable identifier stored on connections and in the API, e.g. `ENABLE_BANKING`. */
    val id: String

    /**
     * Validates [update] and returns the settings to store. A blank or omitted secret keeps the one in [stored].
     * Throws `BadRequestException` when the result is not usable.
     */
    fun mergeSettings(
        stored: Map<String, String>?,
        update: Map<String, String?>,
    ): Map<String, String>

    /** The settings that may be shown to the user: secrets are left out. */
    fun publicSettings(settings: Map<String, String>): Map<String, String>

    /** The URL the bank redirects the user back to after authorization. */
    fun redirectUrl(settings: Map<String, String>): String

    /** The ISO 3166 codes (upper case) of the countries this provider has banks in, sorted. */
    fun listCountries(settings: Map<String, String>): List<String>

    fun listBanks(
        settings: Map<String, String>,
        country: String,
    ): List<ProviderBank>

    /** Returns the authorization URL the user must be redirected to. */
    fun startAuthorization(
        settings: Map<String, String>,
        bankName: String,
        bankCountry: String,
        validUntil: Instant,
        state: String,
    ): String

    fun createSession(
        settings: Map<String, String>,
        code: String,
    ): ProviderSession

    /** The accounts of an existing session, with the same uids and keys as [createSession] returned. */
    fun fetchAccounts(
        settings: Map<String, String>,
        sessionId: String,
        psu: PsuHeaders?,
    ): ProviderAccounts

    fun deleteSession(
        settings: Map<String, String>,
        sessionId: String,
    )

    /**
     * Returns booked transactions only, also incomplete ones, from [dateFrom] to [dateTo], both included, following the
     * provider's pagination.
     */
    fun fetchBookedTransactions(
        settings: Map<String, String>,
        accountUid: String,
        dateFrom: LocalDate,
        dateTo: LocalDate,
        psu: PsuHeaders?,
    ): List<ProviderTransaction>
}
