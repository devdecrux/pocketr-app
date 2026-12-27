package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.banking.BankAccount
import com.decrux.pocketr.api.entities.db.banking.BankConnection
import com.decrux.pocketr.api.entities.db.banking.BankProviderCredentials
import com.decrux.pocketr.api.entities.db.banking.BankTxnSyncLog
import com.decrux.pocketr.api.entities.db.banking.BankTxnSyncLogReason
import com.decrux.pocketr.api.entities.db.ledger.Account
import com.decrux.pocketr.api.entities.db.ledger.AccountStatus
import com.decrux.pocketr.api.entities.db.ledger.Currency
import com.decrux.pocketr.api.exceptions.BadRequestException
import com.decrux.pocketr.api.repositories.AccountRepository
import com.decrux.pocketr.api.repositories.BankAccountRepository
import com.decrux.pocketr.api.repositories.BankConnectionRepository
import com.decrux.pocketr.api.repositories.BankImportedTxnRepository
import com.decrux.pocketr.api.repositories.BankProviderCredentialsRepository
import com.decrux.pocketr.api.repositories.BankTxnSyncLogRepository
import com.decrux.pocketr.api.services.banking.provider.BankDataProvider
import com.decrux.pocketr.api.services.banking.provider.BankProviderErrorCode
import com.decrux.pocketr.api.services.banking.provider.BankProviderException
import com.decrux.pocketr.api.services.banking.provider.ProviderAccounts
import com.decrux.pocketr.api.services.banking.provider.ProviderBank
import com.decrux.pocketr.api.services.banking.provider.ProviderSession
import com.decrux.pocketr.api.services.banking.provider.ProviderTransaction
import com.decrux.pocketr.api.services.banking.provider.PsuHeaders
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.mockito.Mockito.mock
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.SimpleTransactionStatus
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID

@DisplayName("BankSyncServiceImpl")
class BankSyncServiceImplTest {
    private val now = Instant.parse("2026-03-02T04:00:00Z")
    private val today = LocalDate.of(2026, 3, 2)
    private val day = today.minusDays(1)
    private val psu = PsuHeaders("10.0.0.1", "ua", null, null, null)
    private val eur = Currency(code = "EUR", minorUnit = 2, name = "Euro")
    private val jpy = Currency(code = "JPY", minorUnit = 0, name = "Yen")

    private val connections = mutableListOf<BankConnection>()
    private val bankAccounts = mutableListOf<BankAccount>()
    private val inserted = mutableListOf<InsertedRow>()
    private val logged = mutableListOf<BankTxnSyncLog>()
    private val credentialsByOwnerAndProvider = mutableMapOf<Pair<Long, String>, BankProviderCredentials>()
    private val provider = FakeProvider("ENABLE_BANKING")
    private val otherProvider = FakeProvider("OTHER")
    private lateinit var service: BankSyncServiceImpl

    @BeforeEach
    fun setUp() {
        val connectionRepository =
            mock(BankConnectionRepository::class.java) { call ->
                when (call.method.name) {
                    "findAllByValidUntilAfter" -> {
                        connections.filter { it.validUntil.isAfter(call.arguments[0] as Instant) }
                    }

                    "findAllByOwnerUserIdAndValidUntilAfter" -> {
                        connections.filter {
                            it.owner?.userId == call.arguments[0] && it.validUntil.isAfter(call.arguments[1] as Instant)
                        }
                    }

                    "expireSession" -> {
                        val matching = connections.filter { it.id == call.arguments[0] && it.sessionId == call.arguments[1] }
                        matching.forEach { it.validUntil = call.arguments[2] as Instant }
                        matching.size
                    }

                    else -> {
                        null
                    }
                }
            }
        val accountRepository =
            mock(BankAccountRepository::class.java) { call ->
                when (call.method.name) {
                    "findAllByConnectionIdIn" -> {
                        val ids = call.arguments[0] as Collection<*>
                        bankAccounts.filter { it.connection?.id in ids }
                    }

                    else -> {
                        null
                    }
                }
            }
        val txnRepository =
            mock(BankImportedTxnRepository::class.java) { call ->
                when (call.method.name) {
                    "insertIfUnknown" -> {
                        val args = call.arguments
                        inserted.add(
                            InsertedRow(
                                args[1] as UUID,
                                args[2] as String,
                                args[3] as LocalDate,
                                args[4] as Long,
                                args[5] as String,
                            ),
                        )
                        1
                    }

                    else -> {
                        null
                    }
                }
            }
        val syncLogRepository =
            mock(BankTxnSyncLogRepository::class.java) { call ->
                if (call.method.name == "saveAll") {
                    (call.arguments[0] as Iterable<*>).filterIsInstanceTo(logged)
                }
                emptyList<BankTxnSyncLog>()
            }
        val credentialsRepository =
            mock(BankProviderCredentialsRepository::class.java) { call ->
                if (call.method.name == "findByOwnerUserIdAndProvider") {
                    credentialsByOwnerAndProvider[(call.arguments[0] as Long) to (call.arguments[1] as String)]
                } else {
                    null
                }
            }
        val transactionManager =
            mock(PlatformTransactionManager::class.java) { call ->
                if (call.method.name == "getTransaction") SimpleTransactionStatus() else null
            }
        saveSettings(1L, "ENABLE_BANKING", "app-1")
        saveSettings(2L, "ENABLE_BANKING", "app-2")
        saveSettings(1L, "OTHER", "other-1")
        service =
            BankSyncServiceImpl(
                BankProviders(listOf(provider, otherProvider), credentialsRepository),
                connectionRepository,
                accountRepository,
                txnRepository,
                syncLogRepository,
                mock(AccountRepository::class.java),
                transactionManager,
                Clock.fixed(now, ZoneOffset.UTC),
            )
    }

    private fun saveSettings(
        owner: Long,
        providerId: String,
        applicationId: String,
    ) {
        credentialsByOwnerAndProvider[owner to providerId] =
            BankProviderCredentials(owner, providerId, jacksonObjectMapper().writeValueAsString(mapOf("applicationId" to applicationId)))
    }

    @ParameterizedTest(name = "at {0} it asks for {1}")
    @CsvSource(
        // 06:00 in Sofia, in winter and in summer time.
        "2026-03-02T04:00:00Z, 2026-03-01",
        "2026-07-02T03:00:00Z, 2026-07-01",
        // 01:00 in Sofia on 2 March, still 1 March in UTC.
        "2026-03-01T23:00:00Z, 2026-03-01",
    )
    @DisplayName("the nightly run asks for exactly the previous day of the configured zone")
    fun nightlyRunAsksForThePreviousDay(
        runsAt: Instant,
        expectedDay: LocalDate,
    ) {
        bankAccount(connection(owner = 1L, validUntil = Instant.parse("2027-01-01T00:00:00Z")), "uid-1", eur)

        BankSyncScheduler(service, ZoneId.of("Europe/Sofia"), Clock.fixed(runsAt, ZoneOffset.UTC)).run()

        assertEquals(listOf(expectedDay to expectedDay), provider.requestedPeriods)
    }

    @Test
    @DisplayName("Sync now asks for the chosen range as it is, also when it ends after today")
    fun syncUserPassesTheChosenRange() {
        bankAccount(connection(owner = 1L), "uid-1", eur)

        syncAsUser(dateFrom = today.minusDays(10), dateTo = today.plusDays(1))

        assertEquals(listOf(today.minusDays(10) to today.plusDays(1)), provider.requestedPeriods)
    }

    @Test
    @DisplayName("Sync now rejects a range that ends before it starts")
    fun syncUserRejectsAReversedRange() {
        bankAccount(connection(owner = 1L), "uid-1", eur)

        assertThrows<BadRequestException> { syncAsUser(dateFrom = today, dateTo = today.minusDays(1)) }

        assertTrue(provider.requestedPeriods.isEmpty())
    }

    @Test
    @DisplayName("syncAll passes no PSU headers and covers every user's valid connections")
    fun syncAllUsesNullPsu() {
        bankAccount(connection(owner = 1L), "uid-1", eur)
        bankAccount(connection(owner = 2L), "uid-2", eur)
        bankAccount(connection(owner = 2L, validUntil = now.minusSeconds(60)), "uid-expired", eur)

        service.syncAll(day)

        assertEquals(setOf("uid-1", "uid-2"), provider.calls.keys)
        assertTrue(provider.calls.values.all { it.psu == null })
    }

    @Test
    @DisplayName("syncUser passes the caller's PSU headers and touches only the caller's accounts")
    fun syncUserScopedToCaller() {
        bankAccount(connection(owner = 1L), "uid-mine", eur)
        bankAccount(connection(owner = 1L, validUntil = now.minusSeconds(60)), "uid-expired", eur)
        bankAccount(connection(owner = 2L), "uid-other", eur)

        syncAsUser(dateFrom = day, dateTo = today)

        assertEquals(setOf("uid-mine"), provider.calls.keys)
        assertSame(psu, provider.calls.getValue("uid-mine").psu)
    }

    @Test
    @DisplayName("each connection syncs through its own provider with its owner's settings; no settings means skipped")
    fun usesOwnerSettingsOfTheConnectionProvider() {
        bankAccount(connection(owner = 1L), "uid-1", eur)
        bankAccount(connection(owner = 2L), "uid-2", eur)
        bankAccount(connection(owner = 3L), "uid-3", eur)
        bankAccount(connection(owner = 1L, providerId = "OTHER"), "uid-other", eur)
        bankAccount(connection(owner = 2L, providerId = "OTHER"), "uid-other-unset", eur)

        service.syncAll(day)

        assertEquals(setOf("uid-1", "uid-2"), provider.calls.keys)
        assertEquals(mapOf("applicationId" to "app-1"), provider.calls.getValue("uid-1").settings)
        assertEquals(mapOf("applicationId" to "app-2"), provider.calls.getValue("uid-2").settings)
        assertEquals(setOf("uid-other"), otherProvider.calls.keys)
        assertEquals(mapOf("applicationId" to "other-1"), otherProvider.calls.getValue("uid-other").settings)
    }

    @Test
    @DisplayName("session-ended error expires that connection and skips its remaining accounts only")
    fun sessionEndedStopsOnlyThatConnection() {
        val ended = connection(owner = 1L)
        val healthy = connection(owner = 1L)
        val healthyValidUntil = healthy.validUntil
        bankAccount(ended, "uid-ended-1", eur)
        bankAccount(ended, "uid-ended-2", eur)
        bankAccount(healthy, "uid-healthy", eur)
        provider.failures["uid-ended-1"] = BankProviderException(BankProviderErrorCode.SESSION_ENDED, "expired")
        provider.transactions["uid-healthy"] = listOf(txn("ref-1", "10.00", "EUR"))

        service.syncAll(day)

        assertEquals(setOf("uid-ended-1", "uid-healthy"), provider.calls.keys)
        assertEquals(now, ended.validUntil)
        assertEquals(healthyValidUntil, healthy.validUntil)
        assertEquals(listOf("ref-1"), inserted.map { it.externalRef })
    }

    @Test
    @DisplayName("other provider errors skip only that account; the next account still syncs")
    fun otherErrorSkipsOnlyThatAccount() {
        val conn = connection(owner = 1L)
        val validUntil = conn.validUntil
        bankAccount(conn, "uid-fails", eur)
        bankAccount(conn, "uid-ok", eur)
        provider.failures["uid-fails"] = BankProviderException(BankProviderErrorCode.OTHER, "boom")
        provider.transactions["uid-ok"] = listOf(txn("ref-ok", "5.00", "EUR"))

        service.syncAll(day)

        assertEquals(setOf("uid-fails", "uid-ok"), provider.calls.keys)
        assertEquals(validUntil, conn.validUntil)
        assertEquals(listOf("ref-ok"), inserted.map { it.externalRef })
    }

    @Test
    @DisplayName("a refused period is retried once from 89 days ago, with the same end")
    fun refusedPeriodRetriesWithShorterWindow() {
        bankAccount(connection(owner = 1L), "uid-long", eur)
        provider.oldestAllowed = today.minusDays(89)
        provider.transactions["uid-long"] = listOf(txn("ref-1", "10.00", "EUR"))

        syncAsUser(dateFrom = today.minusDays(730), dateTo = today)

        assertEquals(listOf(today.minusDays(730) to today, today.minusDays(89) to today), provider.requestedPeriods)
        assertEquals(listOf("ref-1"), inserted.map { it.externalRef })
    }

    @ParameterizedTest(name = "from {0} to {1} days ago")
    @CsvSource("89, 0", "730, 90")
    @DisplayName("a refused period is not retried when it is already short or ends before the later start")
    fun refusedPeriodIsNotRetried(
        fromDaysAgo: Long,
        toDaysAgo: Long,
    ) {
        bankAccount(connection(owner = 1L), "uid-1", eur)
        provider.oldestAllowed = today.minusDays(30)

        syncAsUser(dateFrom = today.minusDays(fromDaysAgo), dateTo = today.minusDays(toDaysAgo))

        assertEquals(1, provider.requestedPeriods.size)
    }

    @Test
    @DisplayName("archived accounts are not fetched and do not count as failed; a restored one syncs again")
    fun archivedAccountsAreSkipped() {
        val conn = connection(owner = 1L)
        bankAccount(conn, "uid-active", eur)
        val archived = requireNotNull(bankAccount(connection(owner = 1L), "uid-archived", eur).account)
        requireNotNull(bankAccount(conn, "uid-archived-too", eur).account).archive(now)
        archived.archive(now)

        assertEquals(emptyList<String>(), syncAsUser(dateFrom = day, dateTo = day).failedBanks)
        assertEquals(setOf("uid-active"), provider.calls.keys)

        archived.status = AccountStatus.ACTIVE
        syncAsUser(dateFrom = day, dateTo = day)

        assertEquals(setOf("uid-active", "uid-archived"), provider.calls.keys)
    }

    @Test
    @DisplayName("Sync now names each bank that failed once, and still syncs the other banks and accounts")
    fun syncUserNamesTheFailedBanks() {
        credentialsByOwnerAndProvider[1L to "OTHER"] = BankProviderCredentials(1L, "OTHER", "not json")
        bankAccount(connection(owner = 1L, providerId = "OTHER", bankName = "Corrupt"), "uid-corrupt", eur)
        bankAccount(connection(owner = 1L, providerId = "UNKNOWN", bankName = "No provider"), "uid-unknown", eur)
        repeat(2) { index ->
            val partlyFailing = connection(owner = 1L, bankName = "Partly failing")
            bankAccount(partlyFailing, "uid-fails-$index", eur)
            bankAccount(partlyFailing, "uid-ok-$index", eur)
            provider.failures["uid-fails-$index"] = BankProviderException(BankProviderErrorCode.OTHER, "boom")
        }
        bankAccount(connection(owner = 1L, bankName = "Healthy"), "uid-healthy", eur)

        val result = syncAsUser(dateFrom = day, dateTo = today)

        assertEquals(listOf("Corrupt", "No provider", "Partly failing"), result.failedBanks)
        assertEquals(setOf("uid-fails-0", "uid-ok-0", "uid-fails-1", "uid-ok-1", "uid-healthy"), provider.calls.keys)
    }

    @Test
    @DisplayName("stores signed minor units and the full description")
    fun importsConvertedRowsOnly() {
        val conn = connection(owner = 1L)
        bankAccount(conn, "uid-jpy", jpy)
        provider.transactions["uid-jpy"] =
            listOf(
                txn("out", "-1500", "JPY", description = "x".repeat(300)),
            )

        service.syncAll(day)

        assertEquals(1, inserted.size)
        assertEquals("out", inserted[0].externalRef)
        assertEquals(-1500L, inserted[0].amountMinor)
        assertEquals(300, inserted[0].description.length)
        assertTrue(logged.isEmpty())
    }

    @Test
    @DisplayName("logs each transaction it cannot import with its reason and known data, except zero amounts, and imports the rest")
    fun logsWhatItCannotImport() {
        bankAccount(connection(owner = 1L, bankName = "My bank"), "uid-jpy", jpy)
        val unusable = ProviderTransaction(null, null, null, null, null, "", null)
        provider.transactions["uid-jpy"] =
            listOf(
                txn("fine", "10", "JPY"),
                txn("zero", "0.00", "EUR"),
                unusable.copy(amount = BigDecimal.ZERO),
                txn(null, "-10", "JPY").copy(valueDate = today, counterparty = "Shop"),
                txn("other-currency", "10.50", "EUR"),
                txn("fractional", "10.5", "JPY"),
                unusable,
            )

        val result = syncAsUser(dateFrom = day, dateTo = day)

        assertEquals(listOf("fine"), inserted.map { it.externalRef })
        assertEquals(4, result.notImportedCount)
        assertEquals(emptyList<String>(), result.failedBanks)
        assertTrue(logged.all { it.owner?.userId == 1L && it.bankName == "My bank" && it.createdAt == now })
        val common = mapOf("accountName" to "Checking", "bookingDate" to "2026-03-01", "description" to "desc")
        assertEquals(
            listOf(
                BankTxnSyncLogReason.NO_REFERENCE to
                    common + mapOf("valueDate" to "2026-03-02", "amount" to "-10", "currency" to "JPY", "counterparty" to "Shop"),
                BankTxnSyncLogReason.OTHER_CURRENCY to common + mapOf("amount" to "10.50", "currency" to "EUR"),
                BankTxnSyncLogReason.INVALID_AMOUNT to common + mapOf("amount" to "10.5", "currency" to "JPY"),
                BankTxnSyncLogReason.INCOMPLETE to mapOf("accountName" to "Checking"),
            ),
            logged.map { it.reason to it.data },
        )
    }

    @ParameterizedTest(name = "{0} with {1} decimals -> {2}")
    @CsvSource(
        "12.34, 2, 1234",
        "-12.34, 2, -1234",
        "12.30, 2, 1230",
        "12, 2, 1200",
        "1500, 0, 1500",
        "-1500, 0, -1500",
        "1500.00, 0, 1500",
        "1.234, 3, 1234",
        "-0.001, 3, -1",
    )
    @DisplayName("converts amounts to minor units")
    fun convertsToMinorUnits(
        amount: String,
        minorUnit: Int,
        expected: Long,
    ) {
        assertEquals(expected, BankSyncServiceImpl.toMinorUnits(BigDecimal(amount), minorUnit))
    }

    @ParameterizedTest(name = "{0} with {1} decimals is rejected")
    @CsvSource("12.345, 2", "-12.345, 2", "1500.5, 0", "1.2345, 3")
    @DisplayName("rejects amounts with more decimals than the currency allows")
    fun rejectsExcessDecimals(
        amount: String,
        minorUnit: Int,
    ) {
        assertNull(BankSyncServiceImpl.toMinorUnits(BigDecimal(amount), minorUnit))
    }

    private fun syncAsUser(
        dateFrom: LocalDate,
        dateTo: LocalDate,
    ) = service.syncUser(User(userId = 1L), dateFrom, dateTo, psu)

    private fun connection(
        owner: Long,
        validUntil: Instant = now.plus(30, ChronoUnit.DAYS),
        providerId: String = "ENABLE_BANKING",
        bankName: String = "Bank",
    ): BankConnection =
        BankConnection(
            id = UUID.randomUUID(),
            owner = User(userId = owner),
            provider = providerId,
            bankName = bankName,
            validUntil = validUntil,
        ).also { connections.add(it) }

    private fun bankAccount(
        connection: BankConnection,
        uid: String,
        currency: Currency,
    ): BankAccount =
        BankAccount(
            id = UUID.randomUUID(),
            connection = connection,
            account = Account(id = UUID.randomUUID(), name = "Checking", currency = currency),
            providerAccountUid = uid,
        ).also { bankAccounts.add(it) }

    private fun txn(
        ref: String?,
        amount: String,
        currency: String,
        description: String = "desc",
    ) = ProviderTransaction(ref, day, null, BigDecimal(amount), currency, description, null)

    private data class InsertedRow(
        val accountId: UUID,
        val externalRef: String,
        val bookingDate: LocalDate,
        val amountMinor: Long,
        val description: String,
    )

    private data class FetchCall(
        val settings: Map<String, String>,
        val psu: PsuHeaders?,
    )

    private class FakeProvider(
        override val id: String,
    ) : BankDataProvider {
        val calls = linkedMapOf<String, FetchCall>()
        val failures = mutableMapOf<String, BankProviderException>()
        val transactions = mutableMapOf<String, List<ProviderTransaction>>()
        val requestedPeriods = mutableListOf<Pair<LocalDate, LocalDate>>()
        var oldestAllowed: LocalDate? = null

        override fun fetchBookedTransactions(
            settings: Map<String, String>,
            accountUid: String,
            dateFrom: LocalDate,
            dateTo: LocalDate,
            psu: PsuHeaders?,
        ): List<ProviderTransaction> {
            calls[accountUid] = FetchCall(settings, psu)
            requestedPeriods.add(dateFrom to dateTo)
            failures[accountUid]?.let { throw it }
            if (oldestAllowed?.isAfter(dateFrom) == true) {
                throw BankProviderException(BankProviderErrorCode.WRONG_TRANSACTIONS_PERIOD, "period")
            }
            return transactions[accountUid].orEmpty()
        }

        override fun mergeSettings(
            stored: Map<String, String>?,
            update: Map<String, String?>,
        ): Map<String, String> = error("unused")

        override fun publicSettings(settings: Map<String, String>): Map<String, String> = error("unused")

        override fun redirectUrl(settings: Map<String, String>): String = error("unused")

        override fun listCountries(settings: Map<String, String>): List<String> = error("unused")

        override fun listBanks(
            settings: Map<String, String>,
            country: String,
        ): List<ProviderBank> = error("unused")

        override fun startAuthorization(
            settings: Map<String, String>,
            bankName: String,
            bankCountry: String,
            validUntil: Instant,
            state: String,
        ): String = error("unused")

        override fun createSession(
            settings: Map<String, String>,
            code: String,
        ): ProviderSession = error("unused")

        override fun fetchAccounts(
            settings: Map<String, String>,
            sessionId: String,
            psu: PsuHeaders?,
        ): ProviderAccounts = error("unused")

        override fun deleteSession(
            settings: Map<String, String>,
            sessionId: String,
        ) = error("unused")
    }
}
