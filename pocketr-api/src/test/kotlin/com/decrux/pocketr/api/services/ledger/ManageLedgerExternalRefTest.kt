package com.decrux.pocketr.api.services.ledger

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.ledger.Account
import com.decrux.pocketr.api.entities.db.ledger.AccountType
import com.decrux.pocketr.api.entities.db.ledger.Currency
import com.decrux.pocketr.api.entities.db.ledger.LedgerSplit
import com.decrux.pocketr.api.entities.db.ledger.LedgerTxn
import com.decrux.pocketr.api.entities.db.ledger.SplitSide
import com.decrux.pocketr.api.entities.db.ledger.SplitSide.CREDIT
import com.decrux.pocketr.api.entities.db.ledger.SplitSide.DEBIT
import com.decrux.pocketr.api.entities.dtos.CreateSplitDto
import com.decrux.pocketr.api.entities.dtos.CreateTransactionDto
import com.decrux.pocketr.api.repositories.AccountCurrentBalanceRepository
import com.decrux.pocketr.api.repositories.LedgerSplitRepository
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
import com.decrux.pocketr.api.services.user_avatar.UserAvatarService
import com.decrux.pocketr.api.testsupport.UseFlywayPostgresDb
import org.hibernate.exception.ConstraintViolationException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager
import org.springframework.context.annotation.Import
import org.springframework.test.context.bean.override.mockito.MockitoBean
import java.time.LocalDate
import java.util.UUID

/**
 * Runs on the Flyway schema, the only one with the unique (account_id, external_ref) index. A JPA slice, because a full
 * context seeds currencies into the database this container shares with the other Flyway tests.
 */
@DataJpaTest
@UseFlywayPostgresDb
@Import(
    ManageLedgerImpl::class,
    CurrentBalanceSnapshotReadinessState::class,
    CurrencyConversionService::class,
    MinimumSplitCountValidator::class,
    PositiveSplitAmountValidator::class,
    SplitSideValueValidator::class,
    DoubleEntryBalanceValidator::class,
    IndividualModeOwnershipValidator::class,
    HouseholdIdPresenceValidator::class,
    HouseholdMembershipValidator::class,
    HouseholdSharedAccountValidator::class,
    CrossUserAssetAccountTypeValidator::class,
)
@DisplayName("Bank references when a transaction is edited")
class ManageLedgerExternalRefTest
    @Autowired
    constructor(
        private val manageLedger: ManageLedger,
        private val ledgerSplitRepository: LedgerSplitRepository,
        private val accountCurrentBalanceRepository: AccountCurrentBalanceRepository,
        private val testEntityManager: TestEntityManager,
    ) {
        @MockitoBean
        private lateinit var manageHousehold: ManageHousehold

        @MockitoBean
        private lateinit var userAvatarService: UserAvatarService

        private lateinit var user: User
        private lateinit var eur: Currency
        private lateinit var bank: Account
        private lateinit var cash: Account
        private lateinit var expense: Account

        @BeforeEach
        fun setUp() {
            user = testEntityManager.persistAndFlush(User(password = "encoded", email = "external-ref@example.com"))
            eur = testEntityManager.persistAndFlush(Currency(code = "EUR", minorUnit = 2, name = "Euro", symbol = "€"))
            bank = persistAccount("Bank", AccountType.ASSET)
            cash = persistAccount("Cash", AccountType.ASSET)
            expense = persistAccount("Groceries", AccountType.EXPENSE)
        }

        @Test
        @DisplayName("two bank splits on one account keep their own reference exactly once, and the balances follow the edit")
        fun bothReferencesSurviveOnce() {
            val txnId =
                createWithRefs(
                    Line(bank, CREDIT, 1_000, "ref-a"),
                    Line(bank, CREDIT, 2_000, "ref-b"),
                    Line(expense, DEBIT, 3_000),
                )

            // Reordered, one bank amount changed and a third split added on the bank account.
            edit(
                txnId,
                Line(bank, CREDIT, 500),
                Line(bank, CREDIT, 2_500),
                Line(bank, CREDIT, 1_000),
                Line(expense, DEBIT, 4_000),
            )

            assertEquals(
                setOf(
                    Line(bank, CREDIT, 500, "ref-b"),
                    Line(bank, CREDIT, 2_500),
                    Line(bank, CREDIT, 1_000, "ref-a"),
                    Line(expense, DEBIT, 4_000),
                ).map { it.toView() }.toSet(),
                storedSplits().toSet(),
            )
            assertEquals(4, storedSplits().size)
            assertEquals(-4_000L, storedBalance(bank))
            assertEquals(4_000L, storedBalance(expense))
        }

        @Test
        @DisplayName("a reference prefers the same side, falls back to the other side, and is dropped with its account")
        fun referencePreferenceAndDrop() {
            val txnId = createWithRefs(Line(bank, CREDIT, 1_000, "ref-a"), Line(expense, DEBIT, 1_000))

            edit(txnId, Line(bank, DEBIT, 1_000), Line(bank, CREDIT, 1_500), Line(expense, DEBIT, 500))
            assertEquals(listOf(Line(bank, CREDIT, 1_500, "ref-a").toView()), storedSplits().filter { it.externalRef != null })

            edit(txnId, Line(bank, DEBIT, 700), Line(expense, CREDIT, 700))
            assertEquals(listOf(Line(bank, DEBIT, 700, "ref-a").toView()), storedSplits().filter { it.externalRef != null })

            edit(txnId, Line(cash, CREDIT, 700), Line(expense, DEBIT, 700))
            assertEquals(emptyList<SplitView>(), storedSplits().filter { it.externalRef != null })
        }

        @Test
        @DisplayName("the database rejects the same reference on two splits of one account")
        fun duplicateReferenceIsRejected() {
            assertThrows(ConstraintViolationException::class.java) {
                createWithRefs(Line(bank, CREDIT, 1_000, "ref-a"), Line(bank, CREDIT, 2_000, "ref-a"), Line(expense, DEBIT, 3_000))
            }
        }

        /** Creates through the service, so the balances exist, then writes the references as the Inbox does. */
        private fun createWithRefs(vararg lines: Line): UUID {
            val txnId = manageLedger.createTransaction(dto(lines), user).id
            testEntityManager.flush()
            requireNotNull(testEntityManager.find(LedgerTxn::class.java, txnId))
                .splits
                .zip(lines)
                .forEach { (split, line) -> split.externalRef = line.externalRef }
            flushAndClear()
            return txnId
        }

        private fun edit(
            txnId: UUID,
            vararg lines: Line,
        ) {
            manageLedger.updateTransaction(txnId, dto(lines), user)
            flushAndClear()
        }

        private fun flushAndClear() {
            testEntityManager.flush()
            testEntityManager.clear()
        }

        private fun dto(lines: Array<out Line>) =
            CreateTransactionDto(
                txnDate = LocalDate.of(2026, 6, 15),
                currency = "EUR",
                description = "Shop",
                splits = lines.map { CreateSplitDto(requireNotNull(it.account.id), it.side.name, it.amountMinor) },
            )

        private fun storedSplits(): List<SplitView> = ledgerSplitRepository.findAll().map { it.toView() }

        private fun storedBalance(account: Account): Long =
            accountCurrentBalanceRepository.findById(requireNotNull(account.id)).orElseThrow().rawBalanceMinor

        private fun persistAccount(
            name: String,
            type: AccountType,
        ): Account = testEntityManager.persistAndFlush(Account(owner = user, name = name, type = type, currency = eur))

        private fun LedgerSplit.toView() = SplitView(requireNotNull(account?.id), side, amountMinor, externalRef)

        private data class Line(
            val account: Account,
            val side: SplitSide,
            val amountMinor: Long,
            val externalRef: String? = null,
        ) {
            fun toView() = SplitView(requireNotNull(account.id), side, amountMinor, externalRef)
        }

        private data class SplitView(
            val accountId: UUID,
            val side: SplitSide,
            val amountMinor: Long,
            val externalRef: String?,
        )
    }
