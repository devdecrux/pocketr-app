package com.decrux.pocketr.api.services.banking.provider.enablebanking

import com.decrux.pocketr.api.services.banking.provider.BankProviderErrorCode
import com.decrux.pocketr.api.services.banking.provider.ProviderTransaction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate

@DisplayName("EnableBankingMapper")
class EnableBankingMapperTest {
    private fun transaction(
        status: String? = "BOOK",
        entryReference: String? = "entry-1",
        indicator: String? = "DBIT",
        amount: String? = "12.50",
        remittance: List<String>? = null,
    ) = EBTransaction(
        entryReference = entryReference,
        transactionAmount = EBAmount(amount, "eur"),
        creditDebitIndicator = indicator,
        status = status,
        bookingDate = "2026-03-05",
        remittanceInformation = remittance,
    )

    @Test
    fun keepsOnlyBookedTransactions() {
        assertNull(EnableBankingMapper.toTransaction(transaction(status = "PDNG")))
        assertNull(EnableBankingMapper.toTransaction(transaction(status = null)))
    }

    @Test
    fun takesTheReferenceFromEntryReferenceAndTreatsABlankOneAsMissing() {
        assertEquals("entry-1", EnableBankingMapper.toTransaction(transaction())!!.externalRef)
        assertNull(EnableBankingMapper.toTransaction(transaction(entryReference = null))!!.externalRef)
        assertNull(EnableBankingMapper.toTransaction(transaction(entryReference = " "))!!.externalRef)
    }

    @Test
    fun signsAmountByCreditDebitIndicator() {
        val debit = EnableBankingMapper.toTransaction(transaction(indicator = "DBIT", amount = "12.50"))!!
        val credit = EnableBankingMapper.toTransaction(transaction(indicator = "CRDT", amount = "7.00"))!!

        assertEquals(BigDecimal("-12.50"), debit.amount)
        assertEquals(BigDecimal("7.00"), credit.amount)
        assertEquals("EUR", debit.currency)
        assertEquals(LocalDate.of(2026, 3, 5), debit.bookingDate)
    }

    @Test
    fun leavesTheAmountOutWhenItsDirectionIsMissingOrUnknownUnlessItIsZero() {
        assertNull(EnableBankingMapper.toTransaction(transaction(indicator = null, amount = "-12.50"))!!.amount)
        assertNull(EnableBankingMapper.toTransaction(transaction(indicator = "OTHER", amount = "-7.00"))!!.amount)
        assertEquals(BigDecimal("0.00"), EnableBankingMapper.toTransaction(transaction(indicator = null, amount = "0.00"))!!.amount)
    }

    @Test
    fun keepsAnIncompleteBookedTransactionWithTheDataItHas() {
        val source =
            EBTransaction(status = "BOOK", bookingDate = "not a date", valueDate = "2026-03-04", remittanceInformation = listOf("Rent"))

        assertEquals(
            ProviderTransaction(null, null, LocalDate.of(2026, 3, 4), null, null, "Rent", null),
            EnableBankingMapper.toTransaction(source),
        )
    }

    @Test
    fun namesTheOtherSideAsCounterparty() {
        fun counterparty(indicator: String?) =
            EnableBankingMapper
                .toTransaction(transaction(indicator = indicator).copy(creditor = EBParty("Shop"), debtor = EBParty("Employer")))!!
                .counterparty

        assertEquals("Shop", counterparty("DBIT"))
        assertEquals("Employer", counterparty("CRDT"))
        assertNull(counterparty(null))
    }

    @Test
    fun describesWithTheRemittanceTextOnly() {
        val refund = transaction(indicator = "CRDT", remittance = listOf(" Refund from Kino Arena Serdika "))
        val multiLine = transaction(indicator = "CRDT", remittance = listOf("За водата", "From ZHAKLIN V"))

        assertEquals("Refund from Kino Arena Serdika", EnableBankingMapper.toTransaction(refund)!!.description)
        assertEquals("За водата From ZHAKLIN V", EnableBankingMapper.toTransaction(multiLine)!!.description)
        assertEquals("", EnableBankingMapper.toTransaction(transaction())!!.description)
    }

    @Test
    fun keepsTheFullDescription() {
        val result = EnableBankingMapper.toTransaction(transaction(remittance = listOf("x".repeat(300))))!!

        assertEquals(300, result.description.length)
    }

    @Test
    fun masksIbanToLastFourDigits() {
        val account = EBAccount(uid = "u1", accountId = EBAccountId("DE89 3704 0044 0532 0130 00"), product = "Current", currency = "eur")

        val mapped = EnableBankingMapper.toAccount(account)!!

        assertEquals("•••• 3000", mapped.maskedIdentifier)
        assertEquals("Current", mapped.name)
        assertEquals("EUR", mapped.currency)
    }

    @Test
    fun mapsOnlyKnownErrorCodes() {
        listOf("EXPIRED_SESSION", "REVOKED_SESSION", "CLOSED_SESSION", "SESSION_DOES_NOT_EXIST").forEach {
            assertEquals(BankProviderErrorCode.SESSION_ENDED, EnableBankingMapper.toErrorCode(it))
        }
        assertEquals(BankProviderErrorCode.WRONG_TRANSACTIONS_PERIOD, EnableBankingMapper.toErrorCode("WRONG_TRANSACTIONS_PERIOD"))
        assertEquals(BankProviderErrorCode.REDIRECT_URI_NOT_ALLOWED, EnableBankingMapper.toErrorCode("REDIRECT_URI_NOT_ALLOWED"))
        assertEquals(BankProviderErrorCode.OTHER, EnableBankingMapper.toErrorCode("SOMETHING_NEW"))
        assertEquals(BankProviderErrorCode.OTHER, EnableBankingMapper.toErrorCode(null))
    }
}
