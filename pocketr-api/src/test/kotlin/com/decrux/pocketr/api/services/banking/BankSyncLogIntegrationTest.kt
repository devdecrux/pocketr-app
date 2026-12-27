package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.banking.BankAccount
import com.decrux.pocketr.api.entities.db.banking.BankConnection
import com.decrux.pocketr.api.entities.db.banking.BankProviderCredentials
import com.decrux.pocketr.api.entities.db.banking.BankProviderId
import com.decrux.pocketr.api.entities.db.ledger.Account
import com.decrux.pocketr.api.entities.db.ledger.Currency
import com.decrux.pocketr.api.exceptions.NotFoundException
import com.decrux.pocketr.api.repositories.AccountRepository
import com.decrux.pocketr.api.repositories.BankAccountRepository
import com.decrux.pocketr.api.repositories.BankConnectionRepository
import com.decrux.pocketr.api.repositories.BankImportedTxnRepository
import com.decrux.pocketr.api.repositories.BankProviderCredentialsRepository
import com.decrux.pocketr.api.repositories.BankTxnSyncLogRepository
import com.decrux.pocketr.api.services.banking.provider.BankDataProvider
import com.decrux.pocketr.api.services.banking.provider.ProviderTransaction
import com.decrux.pocketr.api.services.banking.provider.PsuHeaders
import com.decrux.pocketr.api.testsupport.UseFlywayPostgresDb
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager
import org.springframework.transaction.PlatformTransactionManager
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@DataJpaTest
@UseFlywayPostgresDb
@DisplayName("Bank sync log")
class BankSyncLogIntegrationTest
    @Autowired
    constructor(
        private val bankConnectionRepository: BankConnectionRepository,
        private val bankAccountRepository: BankAccountRepository,
        private val bankImportedTxnRepository: BankImportedTxnRepository,
        private val bankTxnSyncLogRepository: BankTxnSyncLogRepository,
        private val credentialsRepository: BankProviderCredentialsRepository,
        private val accountRepository: AccountRepository,
        private val transactionManager: PlatformTransactionManager,
        private val testEntityManager: TestEntityManager,
    ) {
        private val providerId = BankProviderId.ENABLE_BANKING
        private val day = LocalDate.of(2026, 3, 1)
        private val firstSync = Instant.parse("2026-03-02T04:00:00Z")
        private val transaction = ProviderTransaction(null, day, day, BigDecimal("-25.00"), "EUR", "За \"водата\"", "Lidl")
        private val syncLog = ManageBankSyncLogImpl(bankTxnSyncLogRepository)
        private lateinit var owner: User

        @BeforeEach
        fun setUp() {
            owner = testEntityManager.persistAndFlush(User(password = "encoded", email = "sync-log@example.com"))
            val eur = testEntityManager.persistAndFlush(Currency(code = "EUR", minorUnit = 2, name = "Euro"))
            val account = testEntityManager.persistAndFlush(Account(owner = owner, name = "Checking", currency = eur))
            testEntityManager.persistAndFlush(BankProviderCredentials(requireNotNull(owner.userId), providerId, "{}"))
            val connection =
                testEntityManager.persistAndFlush(
                    BankConnection(
                        owner = owner,
                        provider = providerId,
                        bankName = "Bank",
                        bankCountry = "BG",
                        sessionId = "session",
                        validUntil = Instant.parse("2026-08-01T00:00:00Z"),
                    ),
                )
            testEntityManager.persistAndFlush(BankAccount(connection = connection, account = account, providerAccountUid = "uid-1"))
        }

        @Test
        @DisplayName("every failure adds an entry, also for identical transactions and a repeated sync")
        fun everyFailureAddsAnEntry() {
            assertEquals(2, sync(listOf(transaction, transaction), firstSync))
            assertEquals(1, sync(listOf(transaction), firstSync.plusSeconds(60)))

            val entries = syncLog.list(owner, 0, 15).content

            assertEquals(listOf(60L, 0L, 0L), entries.map { it.createdAt.epochSecond - firstSync.epochSecond })
            val data =
                mapOf(
                    "accountName" to "Checking",
                    "bookingDate" to "2026-03-01",
                    "valueDate" to "2026-03-01",
                    "amount" to "-25.00",
                    "currency" to "EUR",
                    "description" to "За \"водата\"",
                    "counterparty" to "Lidl",
                )
            assertTrue(entries.all { it.data == data })
        }

        @Test
        @DisplayName("a user can list and delete only their own entries")
        fun entriesBelongToTheirOwner() {
            val stranger = testEntityManager.persistAndFlush(User(password = "encoded", email = "stranger@example.com"))
            sync(listOf(transaction), firstSync)
            val id =
                syncLog
                    .list(owner, 0, 15)
                    .content
                    .single()
                    .id

            assertTrue(syncLog.list(stranger, 0, 15).content.isEmpty())
            assertThrows(NotFoundException::class.java) { syncLog.delete(id, stranger) }
            assertEquals(1, syncLog.list(owner, 0, 15).totalElements)

            syncLog.delete(id, owner)

            assertEquals(0, syncLog.list(owner, 0, 15).totalElements)
        }

        /** Returns the number of transactions that were not imported. Clears the persistence context, so the entries are read from the database. */
        private fun sync(
            transactions: List<ProviderTransaction>,
            at: Instant,
        ): Int {
            val provider =
                mock(BankDataProvider::class.java) { call -> if (call.method.name == "getId") providerId else transactions }
            val service =
                BankSyncServiceImpl(
                    BankProviders(listOf(provider), credentialsRepository),
                    bankConnectionRepository,
                    bankAccountRepository,
                    bankImportedTxnRepository,
                    bankTxnSyncLogRepository,
                    accountRepository,
                    transactionManager,
                    Clock.fixed(at, ZoneOffset.UTC),
                )
            val result = service.syncUser(owner, day, day, PsuHeaders(null, null, null, null, null))
            testEntityManager.flush()
            testEntityManager.clear()
            return result.notImportedCount
        }
    }
