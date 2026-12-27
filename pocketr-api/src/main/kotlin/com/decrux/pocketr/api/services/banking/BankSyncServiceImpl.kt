package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.banking.BankAccount
import com.decrux.pocketr.api.entities.db.banking.BankConnection
import com.decrux.pocketr.api.entities.db.banking.BankTxnSyncLog
import com.decrux.pocketr.api.entities.db.banking.BankTxnSyncLogReason
import com.decrux.pocketr.api.entities.db.banking.BankTxnSyncLogType
import com.decrux.pocketr.api.entities.db.ledger.AccountStatus
import com.decrux.pocketr.api.entities.db.ledger.Currency
import com.decrux.pocketr.api.entities.dtos.BankSyncResultDto
import com.decrux.pocketr.api.exceptions.BadRequestException
import com.decrux.pocketr.api.repositories.AccountRepository
import com.decrux.pocketr.api.repositories.BankAccountRepository
import com.decrux.pocketr.api.repositories.BankConnectionRepository
import com.decrux.pocketr.api.repositories.BankImportedTxnRepository
import com.decrux.pocketr.api.repositories.BankTxnSyncLogRepository
import com.decrux.pocketr.api.services.banking.provider.BankDataProvider
import com.decrux.pocketr.api.services.banking.provider.BankProviderErrorCode
import com.decrux.pocketr.api.services.banking.provider.BankProviderException
import com.decrux.pocketr.api.services.banking.provider.ProviderTransaction
import com.decrux.pocketr.api.services.banking.provider.PsuHeaders
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.math.BigDecimal
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

@Service
class BankSyncServiceImpl(
    private val bankProviders: BankProviders,
    private val bankConnectionRepository: BankConnectionRepository,
    private val bankAccountRepository: BankAccountRepository,
    private val bankImportedTxnRepository: BankImportedTxnRepository,
    private val bankTxnSyncLogRepository: BankTxnSyncLogRepository,
    private val accountRepository: AccountRepository,
    transactionManager: PlatformTransactionManager,
    private val clock: Clock = Clock.systemUTC(),
) : BankSyncService {
    private val transactionTemplate = TransactionTemplate(transactionManager)

    override fun syncAll(day: LocalDate) {
        val connections = bankConnectionRepository.findAllByValidUntilAfter(Instant.now(clock))
        sync(connections, dateFrom = day, dateTo = day, psu = null)
    }

    override fun syncUser(
        user: User,
        dateFrom: LocalDate,
        dateTo: LocalDate,
        psu: PsuHeaders,
    ): BankSyncResultDto {
        if (dateFrom.isAfter(dateTo)) throw BadRequestException("dateFrom must be before or equal to dateTo")
        val ownerId = requireUserId(user)
        val connections = bankConnectionRepository.findAllByOwnerUserIdAndValidUntilAfter(ownerId, Instant.now(clock))
        return sync(connections, dateFrom, dateTo, psu)
    }

    /** Syncs every connection on its own, so a failing one does not stop the others. */
    private fun sync(
        connections: List<BankConnection>,
        dateFrom: LocalDate,
        dateTo: LocalDate,
        psu: PsuHeaders?,
    ): BankSyncResultDto {
        val results =
            connections.map { connection ->
                try {
                    syncConnection(requireNotNull(connection.id), dateFrom, dateTo, psu)
                } catch (ex: RuntimeException) {
                    // Only the type: a JSON parsing message can quote the stored settings.
                    logger.warn("Bank sync failed for connection {}: {}", connection.id, ex.javaClass.simpleName)
                    BankSyncResultDto(failedBanks = listOf(connection.bankName), notImportedCount = 0)
                }
            }
        val notImportedCount = results.sumOf { it.notImportedCount }
        logger.info(
            "Bank sync finished: connections={}, failed={}, transactions not imported={}",
            connections.size,
            results.count { it.failedBanks.isNotEmpty() },
            notImportedCount,
        )
        return BankSyncResultDto(results.flatMap { it.failedBanks }.distinct(), notImportedCount)
    }

    /** The bank counts as failed unless every bank account of the connection was synced; archived ones do not count. */
    private fun syncConnection(
        connectionId: UUID,
        dateFrom: LocalDate,
        dateTo: LocalDate,
        psu: PsuHeaders?,
    ): BankSyncResultDto {
        // Archived Pocketr accounts are left out, because their drafts could not be approved.
        val bankAccounts =
            bankAccountRepository
                .findAllByConnectionIdIn(listOf(connectionId))
                .filter { it.account?.status == AccountStatus.ACTIVE }
        if (bankAccounts.isEmpty()) return BankSyncResultDto(failedBanks = emptyList(), notImportedCount = 0)
        // Loaded together with the bank accounts, so its session is the one their provider ids belong to.
        val connection = requireNotNull(bankAccounts.first().connection)
        val ownerId = requireUserId(requireNotNull(connection.owner))
        val (provider, settings) = bankProviders.getWithSettings(ownerId, connection.provider)
        var allSynced = true
        var notImportedCount = 0
        for (bankAccount in bankAccounts) {
            try {
                notImportedCount += syncAccount(provider, settings, bankAccount, dateFrom, dateTo, psu)
            } catch (ex: BankProviderException) {
                allSynced = false
                logger.warn("Bank sync failed for bank account {}: code={}", bankAccount.id, ex.code)
                if (ex.code == BankProviderErrorCode.SESSION_ENDED) {
                    expireConnection(connectionId, connection.sessionId)
                    break
                }
            } catch (ex: RuntimeException) {
                allSynced = false
                logger.warn("Bank sync failed for bank account {}: {}", bankAccount.id, ex.javaClass.simpleName)
            }
        }
        return BankSyncResultDto(if (allSynced) emptyList() else listOf(connection.bankName), notImportedCount)
    }

    /**
     * Fetches without holding a DB transaction, then inserts all rows and log entries of the account atomically.
     * Returns the number of transactions that were not imported.
     */
    private fun syncAccount(
        provider: BankDataProvider,
        settings: Map<String, String>,
        bankAccount: BankAccount,
        dateFrom: LocalDate,
        dateTo: LocalDate,
        psu: PsuHeaders?,
    ): Int {
        val connection = requireNotNull(bankAccount.connection)
        val account = requireNotNull(bankAccount.account)
        val accountId = requireNotNull(account.id)
        val currency = requireNotNull(account.currency)
        val transactions = fetchTransactions(provider, settings, bankAccount, dateFrom, dateTo, psu)
        // A zero amount has no ledger side, so it cannot be posted or matched. It changes no balance either.
        val checks = transactions.filterNot { it.amount?.signum() == 0 }.map { checkIfImportable(it, currency) }
        val importable = checks.filterIsInstance<CanImport>()
        val logEntries = checks.filterIsInstance<CannotImport>().map { toLogEntry(it, account.name, connection) }
        transactionTemplate.executeWithoutResult {
            // The same account row lock the ledger takes when the Inbox approves or links a draft, so an insert
            // never runs between that write of `ledger_split.external_ref` and the deletion of the draft.
            accountRepository.findAllByIdInOrderByIdAsc(listOf(accountId))
            importable.forEach { txn ->
                bankImportedTxnRepository.insertIfNew(
                    UUID.randomUUID(),
                    accountId,
                    txn.externalRef,
                    txn.bookingDate,
                    txn.amountMinor,
                    txn.description,
                )
            }
            bankTxnSyncLogRepository.saveAll(logEntries)
        }
        return logEntries.size
    }

    /** Retries once with a later start when the bank refuses a period that reaches back too far. */
    private fun fetchTransactions(
        provider: BankDataProvider,
        settings: Map<String, String>,
        bankAccount: BankAccount,
        dateFrom: LocalDate,
        dateTo: LocalDate,
        psu: PsuHeaders?,
    ): List<ProviderTransaction> =
        try {
            provider.fetchBookedTransactions(settings, bankAccount.providerAccountUid, dateFrom, dateTo, psu)
        } catch (ex: BankProviderException) {
            val clampedFrom = LocalDate.now(clock).minusDays(FALLBACK_WINDOW_DAYS)
            val canClamp = clampedFrom.isAfter(dateFrom) && !clampedFrom.isAfter(dateTo)
            if (ex.code != BankProviderErrorCode.WRONG_TRANSACTIONS_PERIOD || !canClamp) throw ex
            logger.warn(
                "Bank refused transactions of bank account {} from {}; retrying from {}",
                bankAccount.id,
                dateFrom,
                clampedFrom,
            )
            provider.fetchBookedTransactions(settings, bankAccount.providerAccountUid, clampedFrom, dateTo, psu)
        }

    private fun checkIfImportable(
        txn: ProviderTransaction,
        currency: Currency,
    ): ImportCheck {
        if (txn.bookingDate == null || txn.amount == null || txn.currency == null) {
            return CannotImport(txn, BankTxnSyncLogReason.INCOMPLETE)
        }
        // Without the bank's reference a later sync could not recognise the row, and would import it again.
        val externalRef = txn.externalRef ?: return CannotImport(txn, BankTxnSyncLogReason.NO_REFERENCE)
        if (!txn.currency.equals(currency.code, ignoreCase = true)) {
            return CannotImport(txn, BankTxnSyncLogReason.OTHER_CURRENCY)
        }
        val amountMinor =
            toMinorUnits(txn.amount, currency.minorUnit.toInt())
                ?: return CannotImport(txn, BankTxnSyncLogReason.INVALID_AMOUNT)
        return CanImport(
            externalRef = externalRef,
            bookingDate = txn.bookingDate,
            amountMinor = amountMinor,
            description = txn.description,
        )
    }

    private fun toLogEntry(
        cannotImport: CannotImport,
        accountName: String,
        connection: BankConnection,
    ): BankTxnSyncLog {
        val txn = cannotImport.txn
        return BankTxnSyncLog(
            owner = connection.owner,
            type = BankTxnSyncLogType.TXN_NOT_IMPORTED,
            reason = cannotImport.reason,
            bankName = connection.bankName,
            data =
                buildMap {
                    put("accountName", accountName)
                    txn.bookingDate?.let { put("bookingDate", it.toString()) }
                    txn.valueDate?.let { put("valueDate", it.toString()) }
                    txn.amount?.let { put("amount", it.toPlainString()) }
                    txn.currency?.let { put("currency", it) }
                    if (txn.description.isNotEmpty()) put("description", txn.description)
                    txn.counterparty?.let { put("counterparty", it) }
                },
            createdAt = Instant.now(clock),
        )
    }

    private fun expireConnection(
        connectionId: UUID,
        sessionId: String,
    ) {
        val updated =
            transactionTemplate.execute {
                bankConnectionRepository.expireSession(connectionId, sessionId, Instant.now(clock))
            }
        if (updated > 0) logger.info("Bank connection {} session ended; marked as expired", connectionId)
    }

    private sealed interface ImportCheck

    private data class CanImport(
        val externalRef: String,
        val bookingDate: LocalDate,
        val amountMinor: Long,
        val description: String,
    ) : ImportCheck

    private data class CannotImport(
        val txn: ProviderTransaction,
        val reason: BankTxnSyncLogReason,
    ) : ImportCheck

    companion object {
        private val logger = LoggerFactory.getLogger(BankSyncServiceImpl::class.java)

        /** Banks commonly serve 90 days at most; one day less, because the bank's "today" can be a day ahead of UTC. */
        private const val FALLBACK_WINDOW_DAYS = 89L

        /** Returns null when [amount] has more decimals than [minorUnit] (or overflows a Long). */
        internal fun toMinorUnits(
            amount: BigDecimal,
            minorUnit: Int,
        ): Long? =
            try {
                amount.movePointRight(minorUnit).longValueExact()
            } catch (_: ArithmeticException) {
                null
            }
    }
}
