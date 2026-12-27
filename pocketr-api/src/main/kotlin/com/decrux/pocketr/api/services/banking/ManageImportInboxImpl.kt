package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.banking.BankImportedTxn
import com.decrux.pocketr.api.entities.db.ledger.LedgerSplit
import com.decrux.pocketr.api.entities.db.ledger.SplitSide
import com.decrux.pocketr.api.entities.dtos.ApproveInboxItemDto
import com.decrux.pocketr.api.entities.dtos.ApproveInboxItemsDto
import com.decrux.pocketr.api.entities.dtos.CreateSplitDto
import com.decrux.pocketr.api.entities.dtos.CreateTransactionDto
import com.decrux.pocketr.api.entities.dtos.InboxItemDto
import com.decrux.pocketr.api.entities.dtos.InboxItemIdsDto
import com.decrux.pocketr.api.entities.dtos.InboxMatchDto
import com.decrux.pocketr.api.entities.dtos.LinkInboxItemDto
import com.decrux.pocketr.api.entities.dtos.PagedDto
import com.decrux.pocketr.api.exceptions.BadRequestException
import com.decrux.pocketr.api.exceptions.NotFoundException
import com.decrux.pocketr.api.repositories.AccountRepository
import com.decrux.pocketr.api.repositories.BankImportedTxnRepository
import com.decrux.pocketr.api.repositories.LedgerSplitRepository
import com.decrux.pocketr.api.repositories.LedgerTxnRepository
import com.decrux.pocketr.api.services.ledger.ManageLedger
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.abs

/**
 * Terminology: the "bank account" is the user's ledger account paired with the bank account
 * (`bank_imported_txn.account_id`); the "counter account" is the other side the user picks when approving.
 *
 * A draft lives only until the user decides. Approve and link write its `external_ref` onto the bank account's split
 * of the ledger transaction and delete the draft, so the sync skips it from then on. Reject deletes the draft only.
 */
@Service
class ManageImportInboxImpl(
    private val bankImportedTxnRepository: BankImportedTxnRepository,
    private val accountRepository: AccountRepository,
    private val ledgerSplitRepository: LedgerSplitRepository,
    private val ledgerTxnRepository: LedgerTxnRepository,
    private val manageLedger: ManageLedger,
) : ManageImportInbox {
    @Transactional(readOnly = true)
    override fun listInbox(
        user: User,
        page: Int,
        size: Int,
    ): PagedDto<InboxItemDto> {
        val userId = requireUserId(user)
        if (page < 0 || size !in 1..MAX_ITEMS) {
            throw BadRequestException("Page must not be negative and size must be between 1 and $MAX_ITEMS")
        }

        val pageable =
            PageRequest.of(
                page,
                size,
                Sort.by(Sort.Direction.DESC, "bookingDate").and(Sort.by(Sort.Direction.ASC, "id")),
            )
        val pageResult = bankImportedTxnRepository.findAllByAccountOwnerUserId(userId, pageable)
        val rows = pageResult.content
        val matches = findMatches(rows)

        val content =
            rows.map { row ->
                val account = requireNotNull(row.account)
                InboxItemDto(
                    id = requireNotNull(row.id),
                    accountId = requireNotNull(account.id),
                    accountName = account.name,
                    bookingDate = row.bookingDate,
                    amountMinor = row.amountMinor,
                    currency = requireNotNull(account.currency).code,
                    description = row.description,
                    match = matches[row.id]?.toMatchDto(),
                )
            }

        return PagedDto(
            content = content,
            page = pageResult.number,
            size = pageResult.size,
            totalElements = pageResult.totalElements,
            totalPages = pageResult.totalPages,
        )
    }

    @Transactional
    override fun approve(
        dto: ApproveInboxItemsDto,
        user: User,
    ) {
        val rows = loadOwnedDrafts(dto.items.map { it.id }, user)
        val itemsById = dto.items.associateBy { it.id }
        rows.forEach { approveOne(it, itemsById.getValue(requireNotNull(it.id)), user) }
    }

    @Transactional
    override fun link(
        id: UUID,
        dto: LinkInboxItemDto,
        user: User,
    ) {
        val row = loadOwnedDrafts(listOf(id), user).single()

        // Serializes concurrent links of the same ledger transaction. Taken before the account lock, the same order as
        // editing and deleting a ledger transaction, so they cannot deadlock.
        ledgerTxnRepository
            .findAndLockById(dto.ledgerTxnId)
            .orElseThrow { BadRequestException(TRANSACTION_DOES_NOT_MATCH) }
        // The lock the sync takes before inserting, so it cannot re-insert the draft while this link is in flight.
        accountRepository.findAllByIdInOrderByIdAsc(listOf(row.requireAccountId()))

        val candidates =
            loadBankMovements(listOf(row)).filter { it.transaction?.id == dto.ledgerTxnId && it.matches(row) }
        if (candidates.isEmpty()) {
            throw BadRequestException(TRANSACTION_DOES_NOT_MATCH)
        }
        val split =
            candidates.firstOrNull { it.externalRef == null }
                ?: throw BadRequestException("Transaction is already linked to another imported bank transaction")

        split.externalRef = row.externalRef
        bankImportedTxnRepository.delete(row)
    }

    @Transactional
    override fun reject(
        dto: InboxItemIdsDto,
        user: User,
    ) {
        bankImportedTxnRepository.deleteAll(loadOwnedDrafts(dto.ids, user))
    }

    private fun approveOne(
        row: BankImportedTxn,
        item: ApproveInboxItemDto,
        user: User,
    ) {
        val bankAccountId = row.requireAccountId()
        if (item.counterAccountId == bankAccountId) {
            throw BadRequestException("Counter account must differ from the bank account")
        }

        val bankSide = bankSideOf(row)
        val counterSide = if (bankSide == SplitSide.DEBIT) SplitSide.CREDIT else SplitSide.DEBIT
        val amount = abs(row.amountMinor)
        val created =
            manageLedger.createTransaction(
                CreateTransactionDto(
                    mode = INDIVIDUAL_MODE,
                    txnDate = row.bookingDate,
                    currency = requireNotNull(row.account?.currency).code,
                    description = row.description,
                    splits =
                        listOf(
                            CreateSplitDto(accountId = bankAccountId, side = bankSide.name, amountMinor = amount),
                            CreateSplitDto(
                                accountId = item.counterAccountId,
                                side = counterSide.name,
                                amountMinor = amount,
                                categoryTagId = item.categoryTagId,
                            ),
                        ),
                ),
                user,
            )

        val bankSplit =
            ledgerTxnRepository
                .findById(created.id)
                .orElseThrow()
                .splits
                .single { it.account?.id == bankAccountId }
        bankSplit.externalRef = row.externalRef
        bankImportedTxnRepository.delete(row)
    }

    /** Loads and row-locks the drafts; unknown ids and rows of other users' accounts are 404. */
    private fun loadOwnedDrafts(
        ids: List<UUID>,
        user: User,
    ): List<BankImportedTxn> {
        val userId = requireUserId(user)
        if (ids.size > MAX_ITEMS) {
            throw BadRequestException("At most $MAX_ITEMS inbox items are allowed per request")
        }
        if (ids.distinct().size != ids.size) {
            throw BadRequestException("Duplicate inbox items")
        }

        val rows = bankImportedTxnRepository.findAndLockOwned(ids, userId)
        if (rows.size != ids.size) {
            throw NotFoundException("Inbox item not found")
        }
        return rows
    }

    /** Suggests at most one split per row and each split at most once, the closest dates first. */
    private fun findMatches(rows: List<BankImportedTxn>): Map<UUID?, LedgerSplit> {
        if (rows.isEmpty()) {
            return emptyMap()
        }

        val freeSplits = loadBankMovements(rows).filter { it.externalRef == null }
        val pairs =
            rows
                .flatMap { row -> freeSplits.filter { it.matches(row) }.map { row to it } }
                .sortedWith(
                    compareBy<Pair<BankImportedTxn, LedgerSplit>> { (row, split) -> split.daysFrom(row) }
                        .thenBy { (_, split) -> requireNotNull(split.transaction).txnDate }
                        .thenBy { (_, split) -> requireNotNull(split.transaction).id },
                )

        val matches = mutableMapOf<UUID?, LedgerSplit>()
        val usedSplitIds = mutableSetOf<UUID?>()
        pairs.forEach { (row, split) ->
            if (row.id !in matches && usedSplitIds.add(split.id)) {
                matches[row.id] = split
            }
        }
        return matches
    }

    private fun loadBankMovements(rows: List<BankImportedTxn>): List<LedgerSplit> =
        ledgerSplitRepository.findBankMovements(
            rows.map { it.requireAccountId() }.distinct(),
            rows.minOf { it.bookingDate }.minusDays(MATCH_WINDOW_DAYS),
            rows.maxOf { it.bookingDate }.plusDays(MATCH_WINDOW_DAYS),
        )

    /** The rules shared by the suggestion and the link; [loadBankMovements] already leaves out opening entries. */
    private fun LedgerSplit.matches(row: BankImportedTxn): Boolean =
        account?.id == row.requireAccountId() &&
            side == bankSideOf(row) &&
            amountMinor == abs(row.amountMinor) &&
            daysFrom(row) <= MATCH_WINDOW_DAYS

    private fun LedgerSplit.daysFrom(row: BankImportedTxn): Long =
        abs(ChronoUnit.DAYS.between(requireNotNull(transaction).txnDate, row.bookingDate))

    private fun BankImportedTxn.requireAccountId(): UUID = requireNotNull(account?.id)

    private fun LedgerSplit.toMatchDto(): InboxMatchDto {
        val txn = requireNotNull(transaction)
        return InboxMatchDto(
            ledgerTxnId = requireNotNull(txn.id),
            txnDate = txn.txnDate,
            description = txn.description,
        )
    }

    /** Money out: bank account credited, counter account debited. Money in: the reverse. */
    private fun bankSideOf(row: BankImportedTxn): SplitSide = if (row.amountMinor < 0) SplitSide.CREDIT else SplitSide.DEBIT

    private companion object {
        const val INDIVIDUAL_MODE = "INDIVIDUAL"
        const val MATCH_WINDOW_DAYS = 3L

        /** Per page and per bulk request; the largest page size the UI offers. */
        const val MAX_ITEMS = 100
        const val TRANSACTION_DOES_NOT_MATCH = "Transaction does not match the imported bank transaction"
    }
}
