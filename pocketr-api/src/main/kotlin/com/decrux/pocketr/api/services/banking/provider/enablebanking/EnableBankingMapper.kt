package com.decrux.pocketr.api.services.banking.provider.enablebanking

import com.decrux.pocketr.api.services.banking.provider.BankProviderErrorCode
import com.decrux.pocketr.api.services.banking.provider.ProviderAccount
import com.decrux.pocketr.api.services.banking.provider.ProviderBank
import com.decrux.pocketr.api.services.banking.provider.ProviderTransaction
import java.math.BigDecimal
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

/** Maps Enable Banking API payloads to the provider-neutral models. */
internal object EnableBankingMapper {
    private const val DEBIT = "DBIT"
    private const val CREDIT = "CRDT"
    private const val BOOKED = "BOOK"

    fun toBank(source: EBASPSP): ProviderBank? {
        val name = source.name?.takeIf { it.isNotBlank() } ?: return null
        val country = source.country?.takeIf { it.isNotBlank() } ?: return null
        return ProviderBank(name, country.uppercase(), source.maximumConsentValidity)
    }

    fun toAccount(source: EBAccount): ProviderAccount? {
        val uid = source.uid?.takeIf { it.isNotBlank() } ?: return null
        val currency = source.currency?.takeIf { it.isNotBlank() } ?: return null
        return ProviderAccount(
            uid = uid,
            // The hash is documented as required. Without it the account stays usable, only not recognised on a reconnect.
            key = source.identificationHash ?: uid,
            name = (source.name ?: source.product)?.trim()?.takeIf { it.isNotEmpty() },
            currency = currency.uppercase(),
            maskedIdentifier = maskIban(source.accountId?.iban),
        )
    }

    /** Returns null for anything that is not booked. */
    fun toTransaction(source: EBTransaction): ProviderTransaction? {
        if (source.status != BOOKED) return null
        val counterparty =
            when (source.creditDebitIndicator) {
                DEBIT -> source.creditor
                CREDIT -> source.debtor
                else -> null
            }
        return ProviderTransaction(
            externalRef = source.entryReference?.takeIf { it.isNotBlank() },
            bookingDate = parseDate(source.bookingDate ?: source.valueDate ?: source.transactionDate),
            valueDate = parseDate(source.valueDate),
            amount = signedAmount(source),
            currency =
                source.transactionAmount
                    ?.currency
                    ?.takeIf { it.isNotBlank() }
                    ?.uppercase(),
            description = describe(source),
            counterparty = counterparty?.name?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    fun toErrorCode(error: String?): BankProviderErrorCode =
        when (error) {
            "EXPIRED_SESSION", "REVOKED_SESSION", "CLOSED_SESSION", "SESSION_DOES_NOT_EXIST" -> BankProviderErrorCode.SESSION_ENDED
            "WRONG_TRANSACTIONS_PERIOD" -> BankProviderErrorCode.WRONG_TRANSACTIONS_PERIOD
            "REDIRECT_URI_NOT_ALLOWED" -> BankProviderErrorCode.REDIRECT_URI_NOT_ALLOWED
            else -> BankProviderErrorCode.OTHER
        }

    fun parseInstant(value: String?) = value?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }

    private fun signedAmount(source: EBTransaction): BigDecimal? {
        val amount =
            source.transactionAmount
                ?.amount
                ?.trim()
                ?.toBigDecimalOrNull() ?: return null
        return when (source.creditDebitIndicator) {
            DEBIT -> amount.abs().negate()

            CREDIT -> amount.abs()

            // Without a direction only zero has a known sign.
            else -> amount.takeIf { it.signum() == 0 }
        }
    }

    /**
     * The bank's own text for the transaction (unstructured remittance information), lines joined by a space.
     * The creditor and debtor names are not used: banks fill them inconsistently, e.g. Revolut names the cardholder
     * as the debtor of a card refund.
     */
    private fun describe(source: EBTransaction): String =
        source.remittanceInformation
            .orEmpty()
            .joinToString(" ")
            .trim()

    private fun maskIban(iban: String?): String? {
        val compact = iban?.filterNot { it.isWhitespace() } ?: return null
        return if (compact.length < 4) null else "•••• ${compact.takeLast(4)}"
    }

    private fun parseDate(value: String?): LocalDate? =
        try {
            value?.let { LocalDate.parse(it.take(10)) }
        } catch (_: DateTimeParseException) {
            null
        }
}
