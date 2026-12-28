package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.banking.BankAccount
import com.decrux.pocketr.api.entities.db.banking.BankConnection
import com.decrux.pocketr.api.entities.db.banking.BankProviderCredentials
import com.decrux.pocketr.api.entities.db.banking.BankProviderId
import com.decrux.pocketr.api.entities.db.ledger.Account
import com.decrux.pocketr.api.entities.db.ledger.Currency
import com.decrux.pocketr.api.repositories.AccountRepository
import com.decrux.pocketr.api.repositories.BankAccountRepository
import com.decrux.pocketr.api.repositories.BankConnectionRepository
import com.decrux.pocketr.api.repositories.BankImportedTxnRepository
import com.decrux.pocketr.api.repositories.BankProviderCredentialsRepository
import com.decrux.pocketr.api.repositories.BankTxnSyncLogRepository
import com.decrux.pocketr.api.repositories.CurrencyRepository
import com.decrux.pocketr.api.repositories.UserRepository
import com.decrux.pocketr.api.services.banking.provider.BankDataProvider
import com.decrux.pocketr.api.services.banking.provider.BankProviderErrorCode
import com.decrux.pocketr.api.services.banking.provider.BankProviderException
import com.decrux.pocketr.api.services.banking.provider.PsuHeaders
import com.decrux.pocketr.api.testsupport.UsePostgresDb
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.PlatformTransactionManager
import java.sql.Timestamp
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@UsePostgresDb
@DisplayName("Bank sync with an ended provider session")
class BankSyncSessionEndedIntegrationTest
    @Autowired
    constructor(
        private val bankConnectionRepository: BankConnectionRepository,
        private val bankAccountRepository: BankAccountRepository,
        private val bankImportedTxnRepository: BankImportedTxnRepository,
        private val bankTxnSyncLogRepository: BankTxnSyncLogRepository,
        private val credentialsRepository: BankProviderCredentialsRepository,
        private val accountRepository: AccountRepository,
        private val currencyRepository: CurrencyRepository,
        private val userRepository: UserRepository,
        private val transactionManager: PlatformTransactionManager,
        private val jdbcTemplate: JdbcTemplate,
    ) {
        private val now = Instant.parse("2026-03-02T04:00:00Z")
        private val oldValidUntil = Instant.parse("2026-04-01T00:00:00Z")
        private val newValidUntil = Instant.parse("2026-08-01T00:00:00Z")
        private val day = LocalDate.of(2026, 3, 1)
        private lateinit var owner: User
        private lateinit var account: Account
        private lateinit var connection: BankConnection

        @BeforeEach
        fun setUp() {
            val eur = currencyRepository.save(Currency(code = "EUR", minorUnit = 2, name = "Euro", symbol = "€"))
            owner = userRepository.save(User(password = "encoded", email = "bank-${UUID.randomUUID()}@test.com"))
            account = accountRepository.save(Account(owner = owner, name = "Bank", currency = eur))
            credentialsRepository.save(BankProviderCredentials(requireNotNull(owner.userId), PROVIDER, "{}"))
            connection =
                bankConnectionRepository.save(
                    BankConnection(
                        owner = owner,
                        provider = PROVIDER,
                        bankName = "Bank",
                        bankCountry = "BG",
                        sessionId = "session-old",
                        validUntil = oldValidUntil,
                    ),
                )
            bankAccountRepository.save(BankAccount(connection = connection, account = account, providerAccountUid = "uid-1"))
        }

        /** Leftover rows would block the account cleanup of other test classes on the same database. */
        @AfterEach
        fun cleanState() {
            bankAccountRepository.deleteAll()
            bankConnectionRepository.deleteAll()
            credentialsRepository.deleteAll()
            accountRepository.delete(account)
            userRepository.delete(owner)
        }

        @Test
        @DisplayName("expires the connection that still uses the ended session")
        fun expiresTheSameSession() {
            syncNowWithEndedSession(duringFetch = {})

            assertEquals("session-old" to now, storedSession())
        }

        @Test
        @DisplayName("leaves a connection alone that was reconnected while the sync was running")
        fun keepsANewerSession() {
            syncNowWithEndedSession(
                duringFetch = {
                    jdbcTemplate.update(
                        "UPDATE bank_connection SET session_id = ?, valid_until = ? WHERE id = ?",
                        "session-new",
                        Timestamp.from(newValidUntil),
                        connection.id,
                    )
                },
            )

            assertEquals("session-new" to newValidUntil, storedSession())
        }

        private fun syncNowWithEndedSession(duringFetch: () -> Unit) {
            val provider =
                mock(BankDataProvider::class.java) { call ->
                    if (call.method.name == "getId") return@mock PROVIDER
                    duringFetch()
                    throw BankProviderException(BankProviderErrorCode.SESSION_ENDED, "expired")
                }
            val service =
                BankSyncServiceImpl(
                    BankProviders(listOf(provider), credentialsRepository),
                    bankConnectionRepository,
                    bankAccountRepository,
                    bankImportedTxnRepository,
                    bankTxnSyncLogRepository,
                    accountRepository,
                    transactionManager,
                    Clock.fixed(now, ZoneOffset.UTC),
                )
            service.syncUser(owner, day, day, PsuHeaders("10.0.0.1", "ua", null, null, null))
        }

        private fun storedSession(): Pair<String, Instant> {
            val stored = bankConnectionRepository.findById(requireNotNull(connection.id)).orElseThrow()
            return stored.sessionId to stored.validUntil
        }

        private companion object {
            val PROVIDER = BankProviderId.ENABLE_BANKING
        }
    }
