package com.decrux.pocketr.api.services.ledger

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.ledger.Account
import com.decrux.pocketr.api.entities.db.ledger.AccountStatus
import com.decrux.pocketr.api.entities.db.ledger.AccountType
import com.decrux.pocketr.api.entities.db.ledger.CategoryTag
import com.decrux.pocketr.api.entities.db.ledger.Currency
import com.decrux.pocketr.api.entities.db.ledger.LedgerSplit
import com.decrux.pocketr.api.entities.db.ledger.LedgerTxn
import com.decrux.pocketr.api.entities.db.ledger.SplitSide
import com.decrux.pocketr.api.entities.dtos.BalanceDto
import com.decrux.pocketr.api.entities.dtos.CreateSplitDto
import com.decrux.pocketr.api.entities.dtos.CreateTransactionDto
import com.decrux.pocketr.api.entities.dtos.PagedDto
import com.decrux.pocketr.api.entities.dtos.SplitDto
import com.decrux.pocketr.api.entities.dtos.TransactionDto
import com.decrux.pocketr.api.entities.dtos.TxnCreatorDto
import com.decrux.pocketr.api.exceptions.BadRequestException
import com.decrux.pocketr.api.exceptions.ForbiddenException
import com.decrux.pocketr.api.exceptions.NotFoundException
import com.decrux.pocketr.api.repositories.AccountCurrentBalanceRepository
import com.decrux.pocketr.api.repositories.AccountRepository
import com.decrux.pocketr.api.repositories.CategoryTagRepository
import com.decrux.pocketr.api.repositories.CurrencyRepository
import com.decrux.pocketr.api.repositories.LedgerSplitRepository
import com.decrux.pocketr.api.repositories.LedgerTxnRepository
import com.decrux.pocketr.api.services.currency.CurrencyConversionService
import com.decrux.pocketr.api.services.household.ManageHousehold
import com.decrux.pocketr.api.services.ledger.validations.CrossUserAssetAccountTypeValidator
import com.decrux.pocketr.api.services.ledger.validations.DoubleEntryBalanceValidator
import com.decrux.pocketr.api.services.ledger.validations.HouseholdIdPresenceValidator
import com.decrux.pocketr.api.services.ledger.validations.HouseholdMembershipValidator
import com.decrux.pocketr.api.services.ledger.validations.HouseholdSharedAccountValidator
import com.decrux.pocketr.api.services.ledger.validations.IndividualModeOwnershipValidator
import com.decrux.pocketr.api.services.ledger.validations.MinimumSplitCountValidator
import com.decrux.pocketr.api.services.ledger.validations.PositiveSplitAmountValidator
import com.decrux.pocketr.api.services.ledger.validations.SplitSideValueValidator
import com.decrux.pocketr.api.services.rollover.RolloverPeriod
import com.decrux.pocketr.api.services.user_avatar.UserAvatarService
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.dao.DataAccessException
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.data.jpa.domain.Specification
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.TimeUnit

@Service
class ManageLedgerImpl(
    private val ledgerTxnRepository: LedgerTxnRepository,
    private val ledgerSplitRepository: LedgerSplitRepository,
    private val accountCurrentBalanceRepository: AccountCurrentBalanceRepository,
    private val accountRepository: AccountRepository,
    private val currencyRepository: CurrencyRepository,
    private val categoryTagRepository: CategoryTagRepository,
    private val manageHousehold: ManageHousehold,
    private val userAvatarService: UserAvatarService,
    private val minimumSplitCountValidator: MinimumSplitCountValidator,
    private val positiveSplitAmountValidator: PositiveSplitAmountValidator,
    private val splitSideValueValidator: SplitSideValueValidator,
    private val doubleEntryBalanceValidator: DoubleEntryBalanceValidator,
    private val currencyConversionService: CurrencyConversionService,
    @Value("\${pocketr.currency.base:EUR}")
    private val baseCurrency: String,
    private val individualModeOwnershipValidator: IndividualModeOwnershipValidator,
    private val householdIdPresenceValidator: HouseholdIdPresenceValidator,
    private val householdMembershipValidator: HouseholdMembershipValidator,
    private val householdSharedAccountValidator: HouseholdSharedAccountValidator,
    private val crossUserAssetAccountTypeValidator: CrossUserAssetAccountTypeValidator,
    @Value("\${ledger.accounts.snapshot.balance.enabled:false}")
    private val currentBalanceSnapshotEnabled: Boolean,
    private val currentBalanceSnapshotReadiness: CurrentBalanceSnapshotReadiness,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ManageLedger {
    @Transactional
    override fun createTransaction(
        dto: CreateTransactionDto,
        creator: User,
    ): TransactionDto {
        val userId = requireNotNull(creator.userId) { USER_ID_MUST_NOT_BE_NULL }
        val isHouseholdMode = dto.mode?.uppercase() == MODE_HOUSEHOLD

        validateSplits(dto.splits)

        val currency = loadCurrency(dto.currency)
        val accountMap = loadAccounts(dto.splits)
        val accounts = accountMap.values.toList()

        validateAccountAccess(dto, accounts, userId, isHouseholdMode)
        validateAccountsActive(accounts)

        val categoryTagMap = loadCategoryTags(dto.splits, userId)
        val txn = buildTransaction(dto, creator, currency, accountMap, categoryTagMap, isHouseholdMode)
        val savedTxn = ledgerTxnRepository.save(txn)
        applyCurrentBalanceProjection(savedTxn.splits)

        return savedTxn.toDto(userAvatarService)
    }

    private fun validateSplits(splits: List<CreateSplitDto>) {
        minimumSplitCountValidator.validate(splits)
        positiveSplitAmountValidator.validate(splits)
        splitSideValueValidator.validate(splits)
        doubleEntryBalanceValidator.validate(splits)
    }

    private fun loadCurrency(currencyCode: String): Currency =
        currencyRepository
            .findById(currencyCode)
            .orElseThrow { BadRequestException("Invalid currency: $currencyCode") }

    private fun loadAccounts(splits: List<CreateSplitDto>): Map<UUID, Account> = loadAccountsByIds(splits.map { it.accountId }.distinct())

    private fun loadAccountsByIds(accountIds: List<UUID>): Map<UUID, Account> {
        val accounts = accountRepository.findAllByIdInOrderByIdAsc(accountIds)
        if (accounts.size != accountIds.size) {
            val foundIds = accounts.map { it.id }.toSet()
            val missingIds = accountIds.filter { it !in foundIds }
            throw BadRequestException("Accounts not found: $missingIds")
        }

        return accounts.associateBy { requireNotNull(it.id) }
    }

    private fun validateAccountAccess(
        dto: CreateTransactionDto,
        accounts: List<Account>,
        userId: Long,
        isHouseholdMode: Boolean,
    ) {
        val nonOwnedAccounts = accounts.filter { it.owner?.userId != userId }
        if (nonOwnedAccounts.isEmpty()) {
            return
        }

        individualModeOwnershipValidator.validate(nonOwnedAccounts, isHouseholdMode)
        val householdId = householdIdPresenceValidator.validate(dto.householdId)
        householdMembershipValidator.validate(manageHousehold, householdId, userId)
        householdSharedAccountValidator.validate(nonOwnedAccounts, manageHousehold, householdId)
        crossUserAssetAccountTypeValidator.validate(accounts, dto.splits, userId)
    }

    private fun validateAccountsActive(accounts: List<Account>) {
        if (accounts.any { it.status == AccountStatus.ARCHIVED }) {
            throw BadRequestException("Archived accounts cannot be used in new transactions")
        }
    }

    private fun loadCategoryTags(
        splits: List<CreateSplitDto>,
        userId: Long,
    ): Map<UUID, CategoryTag> {
        val categoryTagIds = splits.mapNotNull { it.categoryTagId }.distinct()
        if (categoryTagIds.isEmpty()) {
            return emptyMap()
        }

        val tags = categoryTagRepository.findAllById(categoryTagIds)
        if (tags.size != categoryTagIds.size) {
            val foundIds = tags.map { it.id }.toSet()
            val missingIds = categoryTagIds.filter { it !in foundIds }
            throw BadRequestException("Category tags not found: $missingIds")
        }

        tags.forEach { tag ->
            if (tag.owner?.userId != userId) {
                throw ForbiddenException(
                    "Category tag '${tag.name}' is not owned by current user",
                )
            }
        }

        return tags.associateBy { requireNotNull(it.id) }
    }

    private fun buildTransaction(
        dto: CreateTransactionDto,
        creator: User,
        currency: Currency,
        accountMap: Map<UUID, Account>,
        categoryTagMap: Map<UUID, CategoryTag>,
        isHouseholdMode: Boolean,
    ): LedgerTxn {
        val txn =
            LedgerTxn(
                createdBy = creator,
                householdId = if (isHouseholdMode) dto.householdId else null,
                txnDate = dto.txnDate,
                description = dto.description.trim(),
                currency = currency,
            )

        txn.splits = buildSplits(txn, dto, currency, accountMap, categoryTagMap)

        return txn
    }

    @Transactional
    override fun updateTransaction(
        id: UUID,
        dto: CreateTransactionDto,
        user: User,
    ): TransactionDto {
        val userId = requireNotNull(user.userId) { USER_ID_MUST_NOT_BE_NULL }
        val isHouseholdMode = dto.mode?.uppercase() == MODE_HOUSEHOLD
        val txn =
            ledgerTxnRepository
                .findAndLockById(id)
                .orElseThrow { NotFoundException("Transaction not found") }

        validateSplits(dto.splits)
        val currency = loadCurrency(dto.currency)

        val oldAccountIds = txn.splits.map { it.requireAccountId() }.distinct()
        val newAccountIds = dto.splits.map { it.accountId }.distinct()
        // One ordered locking query over old and new accounts keeps lock order deadlock-safe.
        val accountMap = loadAccountsByIds((oldAccountIds + newAccountIds).distinct().sorted())
        val oldAccounts = oldAccountIds.map { accountMap.getValue(it) }
        val newAccounts = newAccountIds.map { accountMap.getValue(it) }

        validateDeleteTransactionAccess(txn, oldAccounts, userId)
        validateAccountsActiveForDeletion(oldAccounts, "edited")
        validateAccountAccess(dto, newAccounts, userId, isHouseholdMode)
        validateAccountsActive(newAccounts)
        val categoryTagMap = loadCategoryTags(dto.splits, userId)

        reverseCurrentBalanceProjection(txn.splits)

        val newSplits = buildSplits(txn, dto, currency, accountMap, categoryTagMap)
        carryExternalRefs(txn.splits, newSplits)
        txn.txnDate = dto.txnDate
        txn.description = dto.description.trim()
        txn.currency = currency
        txn.householdId = if (isHouseholdMode) dto.householdId else null
        txn.splits.clear()
        // Hibernate inserts before it deletes orphans, so a carried bank reference would exist twice for a moment and
        // violate the unique index. Delete the old splits first.
        ledgerTxnRepository.flush()
        txn.splits.addAll(newSplits)
        txn.updatedAt = Instant.now(clock)

        val savedTxn = ledgerTxnRepository.saveAndFlush(txn)
        applyCurrentBalanceProjection(savedTxn.splits)

        return savedTxn.toDto(userAvatarService)
    }

    /**
     * A bank reference stays with its account: each one moves to the best free new split of that account, by side and
     * then by amount. It is dropped when no free split is left, e.g. when the user moves the transaction off the
     * account (the next bank sync then imports that row again).
     */
    private fun carryExternalRefs(
        oldSplits: List<LedgerSplit>,
        newSplits: List<LedgerSplit>,
    ) {
        oldSplits.filter { it.externalRef != null }.forEach { old ->
            newSplits
                .filter { it.externalRef == null && it.requireAccountId() == old.requireAccountId() }
                .maxWithOrNull(compareBy({ it.side == old.side }, { it.amountMinor == old.amountMinor }))
                ?.externalRef = old.externalRef
        }
    }

    @Transactional
    override fun deleteTransaction(
        id: UUID,
        user: User,
    ) {
        val userId = requireNotNull(user.userId) { USER_ID_MUST_NOT_BE_NULL }
        val txn =
            ledgerTxnRepository
                .findAndLockById(id)
                .orElseThrow { NotFoundException("Transaction not found") }
        val accountIds =
            txn.splits
                .map { it.requireAccountId() }
                .distinct()
                .sorted()
        val accounts = accountRepository.findAllByIdInOrderByIdAsc(accountIds)
        check(accounts.size == accountIds.size) { "Transaction references a missing account" }

        validateDeleteTransactionAccess(txn, accounts, userId)
        validateAccountsActiveForDeletion(accounts)
        reverseCurrentBalanceProjection(txn.splits)
        ledgerTxnRepository.delete(txn)
    }

    @Transactional(readOnly = true)
    override fun listTransactions(
        user: User,
        filter: TransactionListFilter,
        page: Int,
        size: Int,
    ): PagedDto<TransactionDto> {
        val userId = requireNotNull(user.userId) { USER_ID_MUST_NOT_BE_NULL }
        val isHouseholdMode = filter.mode?.uppercase() == MODE_HOUSEHOLD

        var spec: Specification<LedgerTxn> =
            if (isHouseholdMode) {
                val hhId =
                    filter.householdId
                        ?: throw BadRequestException("householdId is required for household mode")
                if (!manageHousehold.isActiveMember(hhId, userId)) {
                    throw ForbiddenException(NOT_ACTIVE_HOUSEHOLD_MEMBER)
                }
                val sharedAccountIds = manageHousehold.getSharedAccountIds(hhId)
                if (sharedAccountIds.isEmpty()) {
                    return PagedDto(content = emptyList(), page = page, size = size, totalElements = 0, totalPages = 0)
                }
                LedgerTxnSpecs.hasAnySharedAccount(sharedAccountIds)
            } else {
                LedgerTxnSpecs.forUser(userId)
            }

        filter.dateFrom?.let { spec = spec.and(LedgerTxnSpecs.dateFrom(it)) }
        filter.dateTo?.let { spec = spec.and(LedgerTxnSpecs.dateTo(it)) }
        filter.accountId?.let { spec = spec.and(LedgerTxnSpecs.hasAccount(it)) }
        filter.categoryId?.let { spec = spec.and(LedgerTxnSpecs.hasCategory(it)) }
        if (filter.spendingOnly) {
            spec = spec.and(LedgerTxnSpecs.spendingOnly())
        }

        val pageable =
            PageRequest.of(
                page,
                size,
                Sort.by(Sort.Direction.DESC, "txnDate").and(Sort.by(Sort.Direction.DESC, "createdAt")),
            )
        val pageResult = ledgerTxnRepository.findAll(spec, pageable)

        return PagedDto(
            content = pageResult.content.map { it.toDto(userAvatarService) },
            page = pageResult.number,
            size = pageResult.size,
            totalElements = pageResult.totalElements,
            totalPages = pageResult.totalPages,
        )
    }

    @Transactional(readOnly = true)
    override fun getAccountBalances(
        accountIds: List<UUID>,
        asOf: LocalDate,
        user: User,
        householdId: UUID?,
    ): List<BalanceDto> {
        if (accountIds.isEmpty()) {
            return emptyList()
        }

        val userId = requireNotNull(user.userId) { USER_ID_MUST_NOT_BE_NULL }
        val uniqueAccountIds = accountIds.distinct()
        val accounts = accountRepository.findAllById(uniqueAccountIds)
        if (accounts.size != uniqueAccountIds.size) {
            throw NotFoundException("Account not found")
        }

        if (householdId != null) {
            if (!manageHousehold.isActiveMember(householdId, userId)) {
                throw ForbiddenException(NOT_ACTIVE_HOUSEHOLD_MEMBER)
            }
            val sharedAccountIds = manageHousehold.getSharedAccountIds(householdId)
            if (accounts.any { it.owner?.userId != userId && it.id !in sharedAccountIds }) {
                throw ForbiddenException("Account is not shared into this household")
            }
        } else if (accounts.any { it.owner?.userId != userId }) {
            throw ForbiddenException("Not the owner of this account")
        }

        val accountById = accounts.associateBy { requireNotNull(it.id) }
        val rawBalancesByAccountId =
            resolveRawBalances(
                accountById = accountById,
                asOf = asOf,
                rolloverDay = resolveRolloverDay(user, householdId),
            )
        return uniqueAccountIds.map { accountId ->
            val account = accountById.getValue(accountId)
            val rawBalance = rawBalancesByAccountId[accountId] ?: 0L
            val balanceMinor = if (account.type in DEBIT_NORMAL_TYPES) rawBalance else -rawBalance

            BalanceDto(
                accountId = accountId,
                accountName = account.name,
                accountType = account.type.name,
                currency = requireNotNull(account.currency?.code),
                balanceMinor = balanceMinor,
                asOf = asOf,
            )
        }
    }

    @Transactional(readOnly = true)
    override fun getAccountBalance(
        accountId: UUID,
        asOf: LocalDate,
        user: User,
        householdId: UUID?,
    ): BalanceDto {
        val userId = requireNotNull(user.userId) { USER_ID_MUST_NOT_BE_NULL }

        val account =
            accountRepository
                .findById(accountId)
                .orElseThrow { NotFoundException("Account not found") }

        // In household mode, allow owned or shared accounts after membership is verified.
        if (householdId != null) {
            if (!manageHousehold.isActiveMember(householdId, userId)) {
                throw ForbiddenException(NOT_ACTIVE_HOUSEHOLD_MEMBER)
            }
            if (account.owner?.userId != userId && !manageHousehold.isAccountShared(householdId, accountId)) {
                throw ForbiddenException("Account is not shared into this household")
            }
        } else if (account.owner?.userId != userId) {
            throw ForbiddenException("Not the owner of this account")
        }

        val rawBalance =
            resolveRawBalance(
                accountId = accountId,
                accountType = account.type,
                asOf = asOf,
                rolloverDay = resolveRolloverDay(user, householdId),
            )
        val balanceMinor = if (account.type in DEBIT_NORMAL_TYPES) rawBalance else -rawBalance

        return BalanceDto(
            accountId = requireNotNull(account.id),
            accountName = account.name,
            accountType = account.type.name,
            currency = requireNotNull(account.currency?.code),
            balanceMinor = balanceMinor,
            asOf = asOf,
        )
    }

    private enum class DeltaDirection {
        FORWARD,
        REVERSE,
    }

    private fun validateDeleteTransactionAccess(
        txn: LedgerTxn,
        accounts: List<Account>,
        userId: Long,
    ) {
        val nonOwnedAccounts = accounts.filter { it.owner?.userId != userId }

        if (nonOwnedAccounts.isEmpty()) {
            return
        }

        val householdId =
            txn.householdId
                ?: throw ForbiddenException("Not the owner of this transaction")

        householdMembershipValidator.validate(manageHousehold, householdId, userId)
        householdSharedAccountValidator.validate(nonOwnedAccounts, manageHousehold, householdId)
        crossUserAssetAccountTypeValidator.validate(accounts, txn.splits.map { it.toCreateSplitDto() }, userId)
    }

    private fun validateAccountsActiveForDeletion(
        accounts: List<Account>,
        action: String = "deleted",
    ) {
        if (accounts.any { it.status == AccountStatus.ARCHIVED }) {
            throw BadRequestException("Transactions involving archived accounts cannot be $action")
        }
    }

    private fun LedgerSplit.toCreateSplitDto(): CreateSplitDto =
        CreateSplitDto(
            accountId = requireAccountId(),
            side = side.name,
            amountMinor = amountMinor,
            categoryTagId = categoryTag?.id,
        )

    private fun applyCurrentBalanceProjection(splits: List<LedgerSplit>) {
        applyCurrentBalanceProjectionDeltas(splits, DeltaDirection.FORWARD)
    }

    private fun reverseCurrentBalanceProjection(splits: List<LedgerSplit>) {
        applyCurrentBalanceProjectionDeltas(splits, DeltaDirection.REVERSE)
    }

    private fun applyCurrentBalanceProjectionDeltas(
        splits: List<LedgerSplit>,
        direction: DeltaDirection,
    ) {
        val deltasByAccountId = accumulateDeltasByAccount(splits, direction)
        val orderedDeltasByAccountId = deltasByAccountId.toSortedMap()

        try {
            // Apply projection deltas in a stable account-id order to avoid deadlocks when
            // concurrent transactions touch the same set of accounts through different split orders.
            orderedDeltasByAccountId.forEach { (accountId, delta) ->
                accountCurrentBalanceRepository.addDelta(accountId, delta)
            }
        } catch (ex: RuntimeException) {
            logger.error(
                "Failed to update snapshot balance delta for the transaction; rolling back the entire transaction due to {}",
                ex.message,
                ex,
            )
            throw ex
        }

        logger.debug(
            "Applied current balance snapshot updates for {} account(s) from {} split(s).",
            orderedDeltasByAccountId.size,
            splits.size,
        )
    }

    private fun accumulateDeltasByAccount(
        splits: List<LedgerSplit>,
        direction: DeltaDirection,
    ): MutableMap<UUID, Long> {
        val deltasByAccountId = mutableMapOf<UUID, Long>()

        splits.forEach { split ->
            val accountId = split.requireAccountId()
            val signedDelta = split.toRawSignedDelta(direction)
            val newComputedDelta =
                deltasByAccountId[accountId]
                    ?.let { currentDelta -> Math.addExact(currentDelta, signedDelta) }
                    ?: signedDelta

            if (newComputedDelta == 0L) {
                deltasByAccountId.remove(accountId)
            } else {
                deltasByAccountId[accountId] = newComputedDelta
            }
        }

        return deltasByAccountId
    }

    private fun LedgerSplit.requireAccountId(): UUID = requireNotNull(account?.id) { "Split account ID must not be null" }

    private fun LedgerSplit.toRawSignedDelta(direction: DeltaDirection): Long {
        val delta =
            when (side) {
                SplitSide.DEBIT -> amountMinor
                SplitSide.CREDIT -> -amountMinor
            }
        return when (direction) {
            DeltaDirection.FORWARD -> delta
            DeltaDirection.REVERSE -> Math.negateExact(delta)
        }
    }

    private fun resolveRawBalances(
        accountById: Map<UUID, Account>,
        asOf: LocalDate,
        rolloverDay: Int,
    ): Map<UUID, Long> {
        val startedAt = System.nanoTime()
        val expenseAccountIds = accountById.filterValues { it.type == AccountType.EXPENSE }.keys
        val lifetimeAccountIds = accountById.keys.filterNot { it in expenseAccountIds }
        val balancesByAccountId = mutableMapOf<UUID, Long>()

        if (expenseAccountIds.isNotEmpty()) {
            val period = RolloverPeriod.containing(asOf, rolloverDay)
            balancesByAccountId.putAll(
                computeRawBalancesFromLedgerBetween(
                    accountIds = expenseAccountIds,
                    dateFrom = period.startInclusive,
                    asOf = asOf,
                ),
            )
        }

        if (lifetimeAccountIds.isEmpty()) {
            return balancesByAccountId
        }

        if (!isSnapshotFeatureEligible(asOf)) {
            balancesByAccountId.putAll(
                computeRawBalancesFromLedger(
                    accountIds = lifetimeAccountIds,
                    asOf = asOf,
                    reason = "snapshot balances are only available for today",
                ),
            )
            return balancesByAccountId
        }

        val snapshotEligibleAccountIds =
            lifetimeAccountIds
                .asSequence()
                .filter { accountId -> currentBalanceSnapshotReadiness.isSnapshotAllowed(accountId) }
                .toList()
        if (snapshotEligibleAccountIds.isEmpty()) {
            balancesByAccountId.putAll(
                computeRawBalancesFromLedger(
                    accountIds = lifetimeAccountIds,
                    asOf = asOf,
                    reason = "snapshots are not allowed for the requested accounts",
                ),
            )
            return balancesByAccountId
        }

        val snapshotEligibleAccountId = snapshotEligibleAccountIds.toSet()
        val notSnapshotEligibleAccountId = lifetimeAccountIds.filterNot { it in snapshotEligibleAccountId }

        return try {
            balancesByAccountId.putAll(
                accountCurrentBalanceRepository
                    .findAllByAccountIdIn(snapshotEligibleAccountIds)
                    .associate { requireNotNull(it.accountId) to it.rawBalanceMinor },
            )

            if (notSnapshotEligibleAccountId.isNotEmpty()) {
                balancesByAccountId.putAll(computeRawBalancesFromLedger(notSnapshotEligibleAccountId, asOf))
                logger.debug(
                    "Resolved balances for {} account(s) as of {} using {} snapshot balance(s) and {} computed " +
                        "ledger balance(s). Took {} ms.",
                    accountById.size,
                    asOf,
                    snapshotEligibleAccountIds.size,
                    notSnapshotEligibleAccountId.size + expenseAccountIds.size,
                    elapsedMillis(startedAt),
                )
            } else {
                logger.debug(
                    "Resolved balances for {} account(s) as of {} using current balance snapshots. Took {} ms.",
                    accountById.size,
                    asOf,
                    elapsedMillis(startedAt),
                )
            }

            balancesByAccountId
        } catch (ex: DataAccessException) {
            logger.warn(
                "Failed to read current balance snapshots for {} account(s) as of {}; falling back to computed ledger totals. Took {} ms.",
                accountById.size,
                asOf,
                elapsedMillis(startedAt),
                ex,
            )
            balancesByAccountId.putAll(computeRawBalancesFromLedger(lifetimeAccountIds, asOf))
            balancesByAccountId
        }
    }

    private fun resolveRawBalance(
        accountId: UUID,
        accountType: AccountType,
        asOf: LocalDate,
        rolloverDay: Int,
    ): Long {
        if (accountType == AccountType.EXPENSE) {
            val period = RolloverPeriod.containing(asOf, rolloverDay)
            return computeRawBalanceFromLedgerBetween(
                accountId = accountId,
                dateFrom = period.startInclusive,
                asOf = asOf,
            )
        }

        val startedAt = System.nanoTime()
        if (!shouldUseSnapshotBalance(accountId, asOf)) {
            return computeRawBalanceFromLedger(
                accountId = accountId,
                asOf = asOf,
                reason = "snapshot balances are unavailable for this account and date",
            )
        }

        return try {
            logger.debug(
                "Resolved balance for account {} as of {} using the current balance snapshot. Took {} ms.",
                accountId,
                asOf,
                elapsedMillis(startedAt),
            )
            accountCurrentBalanceRepository
                .findById(accountId)
                .map { it.rawBalanceMinor }
                .orElse(0L)
        } catch (ex: DataAccessException) {
            logger.warn(
                "Failed to read the current balance snapshot for account {} as of {}; falling back to computed ledger totals. Took {} ms.",
                accountId,
                asOf,
                elapsedMillis(startedAt),
                ex,
            )
            computeRawBalanceFromLedger(accountId, asOf)
        }
    }

    private fun computeRawBalancesFromLedger(
        accountIds: Collection<UUID>,
        asOf: LocalDate,
        reason: String? = null,
    ): Map<UUID, Long> {
        val startedAt = System.nanoTime()
        val rawBalancesByAccountId =
            ledgerSplitRepository
                .computeRawBalancesByAccountIds(
                    accountIds,
                    asOf,
                    SplitSide.DEBIT,
                    SplitSide.CREDIT,
                ).associate { it.accountId to it.rawBalance }

        if (reason != null) {
            logger.debug(
                "Resolved balances for {} account(s) as of {} using computed ledger totals because {}. Took {} ms.",
                accountIds.size,
                asOf,
                reason,
                elapsedMillis(startedAt),
            )
        }

        return rawBalancesByAccountId
    }

    private fun computeRawBalanceFromLedger(
        accountId: UUID,
        asOf: LocalDate,
        reason: String? = null,
    ): Long {
        val startedAt = System.nanoTime()
        val rawBalance = ledgerSplitRepository.computeBalance(accountId, asOf, SplitSide.DEBIT, SplitSide.CREDIT)

        if (reason != null) {
            logger.debug(
                "Resolved balance for account {} as of {} using computed ledger totals because {}. Took {} ms.",
                accountId,
                asOf,
                reason,
                elapsedMillis(startedAt),
            )
        }

        return rawBalance
    }

    private fun computeRawBalancesFromLedgerBetween(
        accountIds: Collection<UUID>,
        dateFrom: LocalDate,
        asOf: LocalDate,
    ): Map<UUID, Long> =
        ledgerSplitRepository
            .computeRawBalancesByAccountIdsBetween(
                accountIds,
                dateFrom,
                asOf,
                SplitSide.DEBIT,
                SplitSide.CREDIT,
            ).associate { it.accountId to it.rawBalance }

    private fun computeRawBalanceFromLedgerBetween(
        accountId: UUID,
        dateFrom: LocalDate,
        asOf: LocalDate,
    ): Long =
        ledgerSplitRepository.computeBalanceBetween(
            accountId,
            dateFrom,
            asOf,
            SplitSide.DEBIT,
            SplitSide.CREDIT,
        )

    private fun resolveRolloverDay(
        user: User,
        householdId: UUID?,
    ): Int = householdId?.let { manageHousehold.getRolloverDay(it) } ?: user.rolloverDay

    private fun shouldUseSnapshotBalance(
        accountId: UUID,
        asOf: LocalDate,
    ): Boolean =
        isSnapshotFeatureEligible(asOf) &&
            currentBalanceSnapshotReadiness.isSnapshotAllowed(accountId)

    private fun isSnapshotFeatureEligible(asOf: LocalDate): Boolean =
        currentBalanceSnapshotEnabled &&
            asOf == LocalDate.now(clock)

    private fun elapsedMillis(startedAtNanos: Long): Long = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos)

    private companion object {
        const val USER_ID_MUST_NOT_BE_NULL = "User ID must not be null"
        const val NOT_ACTIVE_HOUSEHOLD_MEMBER = "Not an active member of this household"
        const val MODE_HOUSEHOLD = "HOUSEHOLD"
        private val logger = LoggerFactory.getLogger(ManageLedgerImpl::class.java)
        val DEBIT_NORMAL_TYPES = setOf(AccountType.ASSET, AccountType.EXPENSE)
        val TRANSFER_TYPES = setOf(AccountType.ASSET, AccountType.LIABILITY, AccountType.EQUITY)

        fun LedgerTxn.toDto(avatarService: UserAvatarService): TransactionDto {
            val splitDtos = splits.map { it.toDto() }
            return TransactionDto(
                id = requireNotNull(id) { "Transaction ID must not be null" },
                txnDate = txnDate,
                currency = requireNotNull(currency?.code) { "Currency must not be null" },
                description = description,
                householdId = householdId,
                txnKind = deriveTxnKind(splits),
                createdBy =
                    createdBy?.let {
                        TxnCreatorDto(
                            firstName = it.firstName,
                            lastName = it.lastName,
                            email = it.email,
                            avatar = avatarService.resolveAvatarDataUrl(it.avatarPath),
                        )
                    },
                splits = splitDtos,
                createdAt = createdAt,
                updatedAt = updatedAt,
            )
        }

        fun deriveTxnKind(splits: List<LedgerSplit>): String {
            val accountTypes = splits.mapNotNull { it.account?.type }.toSet()
            return when {
                isOpeningBalanceEntry(splits, accountTypes) -> "OPENING_BALANCE"
                isOpeningDebtEntry(splits, accountTypes) -> "OPENING_DEBT"
                isDebtPayment(splits) -> "DEBT_PAYMENT"
                accountTypes.all { it in TRANSFER_TYPES } -> "TRANSFER"
                accountTypes.any { it == AccountType.EXPENSE } -> "EXPENSE"
                accountTypes.any { it == AccountType.INCOME } -> "INCOME"
                else -> "TRANSFER"
            }
        }

        fun isOpeningBalanceEntry(
            splits: List<LedgerSplit>,
            accountTypes: Set<AccountType> = splits.mapNotNull { it.account?.type }.toSet(),
        ): Boolean =
            splits.size == 2 &&
                accountTypes == setOf(AccountType.ASSET, AccountType.EQUITY)

        fun isOpeningDebtEntry(
            splits: List<LedgerSplit>,
            accountTypes: Set<AccountType> = splits.mapNotNull { it.account?.type }.toSet(),
        ): Boolean =
            splits.size == 2 &&
                accountTypes == setOf(AccountType.LIABILITY, AccountType.EQUITY)

        fun isDebtPayment(splits: List<LedgerSplit>): Boolean {
            val accountTypes = splits.mapNotNull { it.account?.type }.toSet()
            val hasLiabilityDebit =
                splits.any {
                    it.account?.type == AccountType.LIABILITY && it.side == SplitSide.DEBIT
                }
            val hasAssetCredit =
                splits.any {
                    it.account?.type == AccountType.ASSET && it.side == SplitSide.CREDIT
                }
            return accountTypes.all { it == AccountType.ASSET || it == AccountType.LIABILITY } &&
                hasLiabilityDebit &&
                hasAssetCredit
        }

        fun LedgerSplit.toDto(): SplitDto {
            val accountType = requireNotNull(account?.type) { "Account type must not be null" }
            val isDebitNormal = accountType in DEBIT_NORMAL_TYPES
            val increases = (isDebitNormal && side == SplitSide.DEBIT) || (!isDebitNormal && side == SplitSide.CREDIT)
            val effectMinor = if (increases) amountMinor else -amountMinor

            return SplitDto(
                id = requireNotNull(id) { "Split ID must not be null" },
                accountId = requireNotNull(account?.id) { "Account must not be null" },
                accountName = requireNotNull(account?.name) { "Account name must not be null" },
                accountType = accountType.name,
                accountCurrency = requireNotNull(account?.currency?.code) { "Account currency must not be null" },
                side = side.name,
                amountMinor = amountMinor,
                effectMinor = effectMinor,
                exchangeRate = exchangeRate.toPlainString(),
                categoryTagId = categoryTag?.id,
                categoryTagName = categoryTag?.name,
            )
        }
    }

    private fun buildSplits(
        txn: LedgerTxn,
        dto: CreateTransactionDto,
        currency: Currency,
        accountMap: Map<UUID, Account>,
        categoryTagMap: Map<UUID, CategoryTag>,
    ): MutableList<LedgerSplit> =
        dto.splits
            .map { splitDto ->
                val account = accountMap.getValue(splitDto.accountId)
                val accountCurrency = requireNotNull(account.currency) { "Account currency must not be null" }
                val conversion =
                    currencyConversionService.convert(
                        sourceCurrency = currency,
                        targetCurrency = accountCurrency,
                        baseCurrencyCode = baseCurrency,
                        amountMinor = splitDto.amountMinor,
                    )
                LedgerSplit(
                    transaction = txn,
                    account = account,
                    side = SplitSide.valueOf(splitDto.side),
                    amountMinor = conversion.amountMinor,
                    exchangeRate = conversion.exchangeRate,
                    categoryTag = splitDto.categoryTagId?.let { categoryTagMap[it] },
                )
            }.toMutableList()
}
