package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.ledger.Account
import com.decrux.pocketr.api.entities.db.ledger.Currency
import com.decrux.pocketr.api.entities.db.ledger.LedgerSplit
import com.decrux.pocketr.api.entities.db.ledger.LedgerTxn
import com.decrux.pocketr.api.entities.db.ledger.SplitSide
import com.decrux.pocketr.api.repositories.BankImportedTxnRepository
import com.decrux.pocketr.api.testsupport.UseFlywayPostgresDb
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager
import java.time.LocalDate
import java.util.UUID

@DataJpaTest
@UseFlywayPostgresDb
@DisplayName("Bank sync re-sync idempotency")
class BankSyncIdempotencyTest
    @Autowired
    constructor(
        private val bankImportedTxnRepository: BankImportedTxnRepository,
        private val testEntityManager: TestEntityManager,
    ) {
        private val bookingDate = LocalDate.of(2026, 3, 1)
        private lateinit var owner: User
        private lateinit var currency: Currency
        private lateinit var bank: Account
        private lateinit var other: Account

        @BeforeEach
        fun setUp() {
            owner = testEntityManager.persistAndFlush(User(password = "encoded", email = "bank-sync-idem@example.com"))
            currency = testEntityManager.persistAndFlush(Currency(code = "EUR", minorUnit = 2, name = "Euro"))
            bank = testEntityManager.persistAndFlush(Account(owner = owner, name = "Bank", currency = currency))
            other = testEntityManager.persistAndFlush(Account(owner = owner, name = "Other", currency = currency))
        }

        @Test
        @DisplayName("inserting the same (account, external_ref) twice stores one draft and keeps the first")
        fun duplicateDraftIsSkipped() {
            val first = insert("ref-1", -1250L)
            val second = insert("ref-1", -9999L)

            assertEquals(1, first)
            assertEquals(0, second)
            val rows = bankImportedTxnRepository.findAll()
            assertEquals(1, rows.size)
            assertEquals(-1250L, rows[0].amountMinor)
        }

        @Test
        @DisplayName("a ledger split on the account with the external_ref blocks the draft; on another account it does not")
        fun postedTransactionIsSkippedOnlyOnItsAccount() {
            persistLedgerTxn("ref-posted", splitAccount = bank, txnDate = bookingDate.plusDays(2))
            persistLedgerTxn("ref-moved", splitAccount = other, txnDate = bookingDate)

            assertEquals(0, insert("ref-posted", -100L))
            // The user moved this transaction off the bank account, so the bank row comes back as a draft.
            assertEquals(1, insert("ref-moved", -100L))
            assertEquals(listOf("ref-moved"), bankImportedTxnRepository.findAll().map { it.externalRef })
        }

        private fun insert(
            externalRef: String,
            amountMinor: Long,
        ): Int =
            bankImportedTxnRepository.insertIfUnknown(
                UUID.randomUUID(),
                requireNotNull(bank.id),
                externalRef,
                bookingDate,
                amountMinor,
                "row",
            )

        private fun persistLedgerTxn(
            externalRef: String,
            splitAccount: Account,
            txnDate: LocalDate,
        ) {
            val txn =
                LedgerTxn(
                    createdBy = owner,
                    txnDate = txnDate,
                    description = "Shop",
                    currency = currency,
                )
            txn.splits.add(
                LedgerSplit(
                    transaction = txn,
                    account = splitAccount,
                    side = SplitSide.CREDIT,
                    amountMinor = 100,
                    externalRef = externalRef,
                ),
            )
            testEntityManager.persistAndFlush(txn)
        }
    }
