package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.banking.BankImportedTxn
import com.decrux.pocketr.api.entities.db.ledger.Account
import com.decrux.pocketr.api.entities.db.ledger.AccountType
import com.decrux.pocketr.api.entities.db.ledger.CategoryTag
import com.decrux.pocketr.api.entities.db.ledger.Currency
import com.decrux.pocketr.api.entities.db.ledger.SplitSide
import com.decrux.pocketr.api.entities.dtos.ApproveInboxItemDto
import com.decrux.pocketr.api.entities.dtos.ApproveInboxItemsDto
import com.decrux.pocketr.api.entities.dtos.CreateSplitDto
import com.decrux.pocketr.api.entities.dtos.CreateTransactionDto
import com.decrux.pocketr.api.entities.dtos.InboxItemIdsDto
import com.decrux.pocketr.api.entities.dtos.LinkInboxItemDto
import com.decrux.pocketr.api.exceptions.BadRequestException
import com.decrux.pocketr.api.exceptions.NotFoundException
import com.decrux.pocketr.api.repositories.AccountCurrentBalanceRepository
import com.decrux.pocketr.api.repositories.AccountRepository
import com.decrux.pocketr.api.repositories.BankImportedTxnRepository
import com.decrux.pocketr.api.repositories.CategoryTagRepository
import com.decrux.pocketr.api.repositories.CurrencyRepository
import com.decrux.pocketr.api.repositories.LedgerSplitRepository
import com.decrux.pocketr.api.repositories.LedgerTxnRepository
import com.decrux.pocketr.api.repositories.UserRepository
import com.decrux.pocketr.api.services.ledger.ManageLedger
import com.decrux.pocketr.api.testsupport.UsePostgresDb
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@UsePostgresDb
@DisplayName("ManageImportInbox integration")
class ManageImportInboxIntegrationTest
    @Autowired
    constructor(
        private val inbox: ManageImportInbox,
        private val manageLedger: ManageLedger,
        private val userRepository: UserRepository,
        private val accountRepository: AccountRepository,
        private val currencyRepository: CurrencyRepository,
        private val categoryTagRepository: CategoryTagRepository,
        private val ledgerTxnRepository: LedgerTxnRepository,
        private val ledgerSplitRepository: LedgerSplitRepository,
        private val bankImportedTxnRepository: BankImportedTxnRepository,
        private val accountCurrentBalanceRepository: AccountCurrentBalanceRepository,
        private val jdbcTemplate: JdbcTemplate,
        transactionManager: PlatformTransactionManager,
    ) {
        private val tx = TransactionTemplate(transactionManager)
        private lateinit var eur: Currency
        private val today: LocalDate = LocalDate.of(2026, 6, 15)

        @BeforeEach
        fun cleanState() {
            bankImportedTxnRepository.deleteAll()
            accountCurrentBalanceRepository.deleteAll()
            ledgerTxnRepository.deleteAll()
            categoryTagRepository.deleteAll()
            accountRepository.deleteAll()
            userRepository.deleteAll()
            eur =
                currencyRepository.findById("EUR").orElseGet {
                    currencyRepository.save(Currency(code = "EUR", minorUnit = 2, name = "Euro", symbol = "€"))
                }
        }

        /** Leftover drafts would block the account cleanup of other test classes on the same database. */
        @AfterEach
        fun deleteDrafts() {
            bankImportedTxnRepository.deleteAll()
        }

        @Test
        @DisplayName("approving money out debits the counter account with the category and credits the bank account")
        fun postMoneyOut() {
            val user = persistUser()
            val bank = persistAccount(user, "Bank", AccountType.ASSET)
            val expense = persistAccount(user, "Groceries", AccountType.EXPENSE)
            val tag = persistTag(user, "Food")
            val row = persistImport(bank, -1_250, today, "Lidl")

            inbox.approve(ApproveInboxItemsDto(listOf(ApproveInboxItemDto(row.id(), expense.id(), tag.id()))), user)

            val txnId = requireNotNull(ledgerTxnIdOf(row))
            val txn = ledgerTxnRepository.findOneById(txnId).orElseThrow()
            assertEquals(today, txn.txnDate)
            assertEquals("Lidl", txn.description)
            assertFalse(bankImportedTxnRepository.existsById(row.id()))
            val splits = splitsOf(txnId)
            assertEquals(2, splits.size)
            assertEquals(SplitView(bank.id(), SplitSide.CREDIT, 1_250, null), splits.single { it.accountId == bank.id() })
            assertEquals(SplitView(expense.id(), SplitSide.DEBIT, 1_250, tag.id()), splits.single { it.accountId == expense.id() })
            assertTrue(listItems(user).isEmpty())
        }

        @Test
        @DisplayName("approving money in debits the bank account and credits the counter account")
        fun postMoneyIn() {
            val user = persistUser()
            val bank = persistAccount(user, "Bank", AccountType.ASSET)
            val income = persistAccount(user, "Salary", AccountType.INCOME)
            val row = persistImport(bank, 300_000, today, "")

            inbox.approve(ApproveInboxItemsDto(listOf(ApproveInboxItemDto(row.id(), income.id()))), user)

            val splits = splitsOf(requireNotNull(ledgerTxnIdOf(row)))
            assertEquals(SplitView(bank.id(), SplitSide.DEBIT, 300_000, null), splits.single { it.accountId == bank.id() })
            assertEquals(SplitView(income.id(), SplitSide.CREDIT, 300_000, null), splits.single { it.accountId == income.id() })
        }

        @Test
        @DisplayName("editing an approved transaction keeps the bank reference unless the bank account is replaced")
        fun editKeepsReferenceOnItsAccount() {
            val user = persistUser()
            val bank = persistAccount(user, "Bank", AccountType.ASSET)
            val cash = persistAccount(user, "Cash", AccountType.ASSET)
            val expense = persistAccount(user, "Groceries", AccountType.EXPENSE)
            val row = persistImport(bank, -1_250, today, "Lidl")
            inbox.approve(ApproveInboxItemsDto(listOf(ApproveInboxItemDto(row.id(), expense.id()))), user)
            val txnId = requireNotNull(ledgerTxnIdOf(row))

            manageLedger.updateTransaction(txnId, transferDto(bank, expense, 1_300, "Lidl edited"), user)
            assertEquals(txnId, ledgerTxnIdOf(row))

            manageLedger.updateTransaction(txnId, transferDto(cash, expense, 1_300, "Lidl cash"), user)
            assertNull(ledgerTxnIdOf(row))
        }

        @Test
        @DisplayName("approving keeps a description longer than 255 characters whole")
        fun postKeepsLongDescription() {
            val user = persistUser()
            val bank = persistAccount(user, "Bank", AccountType.ASSET)
            val expense = persistAccount(user, "Groceries", AccountType.EXPENSE)
            val long = "x".repeat(300)
            val row = persistImport(bank, -100, today, long)

            inbox.approve(ApproveInboxItemsDto(listOf(ApproveInboxItemDto(row.id(), expense.id()))), user)

            assertEquals(long, ledgerTxnRepository.findOneById(requireNotNull(ledgerTxnIdOf(row))).orElseThrow().description)
        }

        @Test
        @DisplayName("bulk approve rolls back every item when one fails")
        fun bulkPostRollsBack() {
            val user = persistUser()
            val other = persistUser()
            val bank = persistAccount(user, "Bank", AccountType.ASSET)
            val expense = persistAccount(user, "Groceries", AccountType.EXPENSE)
            val foreignExpense = persistAccount(other, "Foreign", AccountType.EXPENSE)
            val ok = persistImport(bank, -100, today, "ok")
            val bad = persistImport(bank, -200, today, "bad")

            assertThrows(RuntimeException::class.java) {
                inbox.approve(
                    ApproveInboxItemsDto(
                        listOf(
                            ApproveInboxItemDto(ok.id(), expense.id()),
                            ApproveInboxItemDto(bad.id(), foreignExpense.id()),
                        ),
                    ),
                    user,
                )
            }

            assertTrue(bankImportedTxnRepository.existsById(ok.id()))
            assertTrue(bankImportedTxnRepository.existsById(bad.id()))
            assertEquals(0L, ledgerTxnRepository.count())
            assertEquals(0L, ledgerSplitRepository.count())
        }

        @Test
        @DisplayName("approve rejects duplicate ids and drafts that are already approved")
        fun postRejectsNonDrafts() {
            val user = persistUser()
            val bank = persistAccount(user, "Bank", AccountType.ASSET)
            val expense = persistAccount(user, "Groceries", AccountType.EXPENSE)
            val fresh = persistImport(bank, -200, today, "fresh")

            assertThrows(BadRequestException::class.java) {
                inbox.approve(
                    ApproveInboxItemsDto(
                        listOf(ApproveInboxItemDto(fresh.id(), expense.id()), ApproveInboxItemDto(fresh.id(), expense.id())),
                    ),
                    user,
                )
            }

            inbox.approve(ApproveInboxItemsDto(listOf(ApproveInboxItemDto(fresh.id(), expense.id()))), user)
            assertThrows(NotFoundException::class.java) {
                inbox.approve(ApproveInboxItemsDto(listOf(ApproveInboxItemDto(fresh.id(), expense.id()))), user)
            }
            assertEquals(1L, ledgerTxnRepository.count())
        }

        @Test
        @DisplayName("link accepts only a transaction on the bank account with the same side and amount")
        fun linkValidation() {
            val user = persistUser()
            val bank = persistAccount(user, "Bank", AccountType.ASSET)
            val otherAsset = persistAccount(user, "Savings", AccountType.ASSET)
            val expense = persistAccount(user, "Groceries", AccountType.EXPENSE)
            val income = persistAccount(user, "Salary", AccountType.INCOME)
            val row = persistImport(bank, -1_000, today, "Shop")

            val wrongAmount = postLedgerTxn(user, today, bank, SplitSide.CREDIT, 999, expense)
            val wrongSide = postLedgerTxn(user, today, bank, SplitSide.DEBIT, 1_000, income)
            val wrongAccount = postLedgerTxn(user, today, otherAsset, SplitSide.CREDIT, 1_000, expense)

            listOf(wrongAmount, wrongSide, wrongAccount, UUID.randomUUID()).forEach { ledgerTxnId ->
                assertThrows(BadRequestException::class.java) { inbox.link(row.id(), LinkInboxItemDto(ledgerTxnId), user) }
            }
            assertTrue(bankImportedTxnRepository.existsById(row.id()))

            val valid = postLedgerTxn(user, today, bank, SplitSide.CREDIT, 1_000, expense)
            inbox.link(row.id(), LinkInboxItemDto(valid), user)
            assertEquals(valid, ledgerTxnIdOf(row))
            assertFalse(bankImportedTxnRepository.existsById(row.id()))
        }

        @Test
        @DisplayName("link rejects what the suggestion skips: opening balances and dates outside the window")
        fun linkFollowsSuggestionRules() {
            val user = persistUser()
            val bank = persistAccount(user, "Bank", AccountType.ASSET)
            val equity = persistAccount(user, "Opening balance", AccountType.EQUITY)
            val income = persistAccount(user, "Salary", AccountType.INCOME)
            val row = persistImport(bank, 1_000, today, "Salary")
            val opening = postLedgerTxn(user, today, bank, SplitSide.DEBIT, 1_000, equity)
            val tooOld = postLedgerTxn(user, today.minusDays(4), bank, SplitSide.DEBIT, 1_000, income)

            assertNull(listItems(user).single().match)
            listOf(opening, tooOld).forEach { ledgerTxnId ->
                assertThrows(BadRequestException::class.java) { inbox.link(row.id(), LinkInboxItemDto(ledgerTxnId), user) }
            }
            assertTrue(bankImportedTxnRepository.existsById(row.id()))
        }

        @Test
        @DisplayName("two drafts on a page never get the same ledger transaction; the closest date gets it")
        fun matchIsSuggestedOnce() {
            val user = persistUser()
            val bank = persistAccount(user, "Bank", AccountType.ASSET)
            val expense = persistAccount(user, "Groceries", AccountType.EXPENSE)
            val later = persistImport(bank, -1_000, today.plusDays(2), "later")
            val sameDay = persistImport(bank, -1_000, today, "same day")
            val ledgerTxnId = postLedgerTxn(user, today, bank, SplitSide.CREDIT, 1_000, expense)

            val matches = listItems(user).associate { it.id to it.match?.ledgerTxnId }

            assertEquals(mapOf(later.id() to null, sameDay.id() to ledgerTxnId), matches)
        }

        @Test
        @DisplayName("link rejects a transaction already linked to another bank transaction")
        fun linkRejectsAlreadyLinked() {
            val user = persistUser()
            val bank = persistAccount(user, "Bank", AccountType.ASSET)
            val expense = persistAccount(user, "Groceries", AccountType.EXPENSE)
            val first = persistImport(bank, -1_000, today, "first")
            val second = persistImport(bank, -1_000, today, "second")
            val ledgerTxnId = postLedgerTxn(user, today, bank, SplitSide.CREDIT, 1_000, expense)

            inbox.link(first.id(), LinkInboxItemDto(ledgerTxnId), user)

            assertThrows(BadRequestException::class.java) { inbox.link(second.id(), LinkInboxItemDto(ledgerTxnId), user) }
            assertTrue(bankImportedTxnRepository.existsById(second.id()))
        }

        @Test
        @DisplayName("match candidate honours the three day window, same side and amount, and picks the closest date")
        fun matchCandidate() {
            val user = persistUser()
            val bank = persistAccount(user, "Bank", AccountType.ASSET)
            val expense = persistAccount(user, "Groceries", AccountType.EXPENSE)
            val income = persistAccount(user, "Salary", AccountType.INCOME)
            persistImport(bank, -1_000, today, "out")

            postLedgerTxn(user, today.minusDays(4), bank, SplitSide.CREDIT, 1_000, expense)
            postLedgerTxn(user, today.plusDays(4), bank, SplitSide.CREDIT, 1_000, expense)
            postLedgerTxn(user, today, bank, SplitSide.DEBIT, 1_000, income)
            postLedgerTxn(user, today, bank, SplitSide.CREDIT, 1_001, expense)
            assertNull(listItems(user).single().match)

            val edge = postLedgerTxn(user, today.minusDays(3), bank, SplitSide.CREDIT, 1_000, expense)
            assertEquals(
                edge,
                listItems(user)
                    .single()
                    .match
                    ?.ledgerTxnId,
            )

            val closest = postLedgerTxn(user, today.plusDays(1), bank, SplitSide.CREDIT, 1_000, expense)
            val match = listItems(user).single().match
            assertEquals(closest, match?.ledgerTxnId)
            assertEquals(today.plusDays(1), match?.txnDate)
        }

        @Test
        @DisplayName("match candidate skips transactions already linked on the same account")
        fun matchExcludesLinked() {
            val user = persistUser()
            val bank = persistAccount(user, "Bank", AccountType.ASSET)
            val expense = persistAccount(user, "Groceries", AccountType.EXPENSE)
            val linked = persistImport(bank, -1_000, today, "linked")
            val ledgerTxnId = postLedgerTxn(user, today, bank, SplitSide.CREDIT, 1_000, expense)
            inbox.link(linked.id(), LinkInboxItemDto(ledgerTxnId), user)

            persistImport(bank, -1_000, today, "duplicate payment")

            val item = listItems(user).single()
            assertEquals("duplicate payment", item.description)
            assertNull(item.match)
        }

        @Test
        @DisplayName("a transfer approved from one bank account is the match for the import on the other")
        fun transferMatchesOtherSide() {
            val user = persistUser()
            val bankA = persistAccount(user, "Bank A", AccountType.ASSET)
            val bankB = persistAccount(user, "Bank B", AccountType.ASSET)
            val rowA = persistImport(bankA, -5_000, today, "to B")
            val rowB = persistImport(bankB, 5_000, today.plusDays(1), "from A")

            inbox.approve(ApproveInboxItemsDto(listOf(ApproveInboxItemDto(rowA.id(), bankB.id()))), user)

            val items = listItems(user)
            assertEquals(listOf(rowB.id()), items.map { it.id })
            val posted = requireNotNull(ledgerTxnIdOf(rowA))
            assertEquals(posted, items.single().match?.ledgerTxnId)

            inbox.link(rowB.id(), LinkInboxItemDto(posted), user)
            assertEquals(posted, ledgerTxnIdOf(rowB))
            assertTrue(listItems(user).isEmpty())
        }

        @Test
        @DisplayName("listInbox pages in booking date desc, id asc order with totals and matches only for the page")
        fun listInboxPaging() {
            val user = persistUser()
            val bank = persistAccount(user, "Bank", AccountType.ASSET)
            val expense = persistAccount(user, "Groceries", AccountType.EXPENSE)
            val newest = persistImport(bank, -100, today.plusDays(2), "newest")
            val sameDay =
                listOf(
                    persistImport(bank, -200, today, "a"),
                    persistImport(bank, -300, today, "b"),
                ).sortedBy { it.id().toString() }
            val oldest = persistImport(bank, -400, today.minusDays(5), "oldest")
            val matchTxn = postLedgerTxn(user, today.minusDays(5), bank, SplitSide.CREDIT, 400, expense)
            val expectedOrder = listOf(newest.id(), sameDay[0].id(), sameDay[1].id(), oldest.id())

            val first = inbox.listInbox(user, 0, 3)
            assertEquals(expectedOrder.take(3), first.content.map { it.id })
            assertEquals(0, first.page)
            assertEquals(3, first.size)
            assertEquals(4L, first.totalElements)
            assertEquals(2, first.totalPages)
            assertTrue(first.content.all { it.match == null })

            val second = inbox.listInbox(user, 1, 3)
            assertEquals(expectedOrder.drop(3), second.content.map { it.id })
            assertEquals(1, second.page)
            assertEquals(
                matchTxn,
                second.content
                    .single()
                    .match
                    ?.ledgerTxnId,
            )

            val beyond = inbox.listInbox(user, 5, 3)
            assertTrue(beyond.content.isEmpty())
            assertEquals(4L, beyond.totalElements)
        }

        @Test
        @DisplayName("page, page size and bulk size outside the limits are bad requests, also without accounts")
        fun limits() {
            val user = persistUser()
            val tooMany = List(101) { UUID.randomUUID() }

            assertThrows(BadRequestException::class.java) { inbox.listInbox(user, -1, 15) }
            assertThrows(BadRequestException::class.java) { inbox.listInbox(user, 0, 0) }
            assertThrows(BadRequestException::class.java) { inbox.listInbox(user, 0, 101) }
            assertThrows(BadRequestException::class.java) { inbox.reject(InboxItemIdsDto(tooMany), user) }
            assertThrows(BadRequestException::class.java) {
                inbox.approve(ApproveInboxItemsDto(tooMany.map { ApproveInboxItemDto(it, UUID.randomUUID()) }), user)
            }
        }

        @Test
        @DisplayName("reject deletes the drafts and leaves the ledger untouched")
        fun rejectDeletesDrafts() {
            val user = persistUser()
            val bank = persistAccount(user, "Bank", AccountType.ASSET)
            val first = persistImport(bank, -100, today, "a")
            val second = persistImport(bank, -200, today, "b")
            val kept = persistImport(bank, -300, today, "c")

            inbox.reject(InboxItemIdsDto(listOf(first.id(), second.id())), user)

            assertEquals(listOf(kept.id()), listItems(user).map { it.id })
            assertEquals(0L, ledgerTxnRepository.count())
        }

        @Test
        @DisplayName("another user's or unknown imports are 404 and nothing is changed")
        fun foreignImportsAreNotFound() {
            val owner = persistUser()
            val intruder = persistUser()
            val bank = persistAccount(owner, "Bank", AccountType.ASSET)
            val intruderExpense = persistAccount(intruder, "Mine", AccountType.EXPENSE)
            val intruderAsset = persistAccount(intruder, "Mine bank", AccountType.ASSET)
            val row = persistImport(bank, -100, today, "a")
            val ledgerTxnId = postLedgerTxn(intruder, today, intruderAsset, SplitSide.CREDIT, 100, intruderExpense)
            val unknown = UUID.randomUUID()

            listOf(row.id(), unknown).forEach { id ->
                assertThrows(NotFoundException::class.java) {
                    inbox.approve(ApproveInboxItemsDto(listOf(ApproveInboxItemDto(id, intruderExpense.id()))), intruder)
                }
                assertThrows(NotFoundException::class.java) { inbox.link(id, LinkInboxItemDto(ledgerTxnId), intruder) }
                assertThrows(NotFoundException::class.java) { inbox.reject(InboxItemIdsDto(listOf(id)), intruder) }
            }

            assertTrue(listItems(intruder).isEmpty())
            assertTrue(bankImportedTxnRepository.existsById(row.id()))
            assertNull(ledgerTxnIdOf(row))
        }

        @Test
        @DisplayName("an approve waiting for a draft that another request removes is 404 and approves nothing")
        fun concurrentPostOfRemovedDraft() {
            val user = persistUser()
            val bank = persistAccount(user, "Bank", AccountType.ASSET)
            val expense = persistAccount(user, "Groceries", AccountType.EXPENSE)
            val row = persistImport(bank, -100, today, "a")

            val post =
                tx.execute {
                    inbox.reject(InboxItemIdsDto(listOf(row.id())), user)
                    startBlocked { inbox.approve(ApproveInboxItemsDto(listOf(ApproveInboxItemDto(row.id(), expense.id()))), user) }
                }

            val failure = assertThrows(ExecutionException::class.java) { post.get(10, TimeUnit.SECONDS) }
            assertEquals(NotFoundException::class.java, failure.cause?.javaClass)
            assertEquals(0L, ledgerTxnRepository.count())
        }

        @Test
        @DisplayName("link waits for an edit of the same ledger transaction without a deadlock")
        fun linkLocksLikeLedgerEdit() {
            val user = persistUser()
            val bank = persistAccount(user, "Bank", AccountType.ASSET)
            val expense = persistAccount(user, "Groceries", AccountType.EXPENSE)
            val row = persistImport(bank, -1_000, today, "Shop")
            val ledgerTxnId = postLedgerTxn(user, today, bank, SplitSide.CREDIT, 1_000, expense)

            val link =
                tx.execute {
                    ledgerTxnRepository.findAndLockById(ledgerTxnId)
                    val started = startBlocked { inbox.link(row.id(), LinkInboxItemDto(ledgerTxnId), user) }
                    manageLedger.updateTransaction(ledgerTxnId, transferDto(bank, expense, 1_000, "edited"), user)
                    started
                }

            link.get(10, TimeUnit.SECONDS)
            assertEquals(ledgerTxnId, ledgerTxnIdOf(row))
        }

        /** Runs [action] on another thread and returns once it waits for a lock that the current transaction holds. */
        private fun startBlocked(action: () -> Unit): CompletableFuture<Void> {
            val future = CompletableFuture.runAsync(action)
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (jdbcTemplate.queryForObject("SELECT count(*) FROM pg_locks WHERE NOT granted", Long::class.java) == 0L) {
                check(!future.isDone && System.nanoTime() < deadline) { "The action did not wait for a lock" }
                Thread.sleep(20)
            }
            return future
        }

        private fun persistUser(): User =
            userRepository.save(User(password = "encoded-password", email = "inbox-${UUID.randomUUID()}@test.com"))

        private fun persistAccount(
            user: User,
            name: String,
            type: AccountType,
        ): Account = accountRepository.save(Account(owner = user, name = "$name-${UUID.randomUUID()}", type = type, currency = eur))

        private fun persistTag(
            user: User,
            name: String,
        ): CategoryTag = categoryTagRepository.save(CategoryTag(owner = user, name = name))

        private fun listItems(user: User) = inbox.listInbox(user, 0, 100).content

        private fun persistImport(
            account: Account,
            amountMinor: Long,
            bookingDate: LocalDate,
            description: String,
        ): BankImportedTxn =
            bankImportedTxnRepository.save(
                BankImportedTxn(
                    account = account,
                    externalRef = UUID.randomUUID().toString(),
                    bookingDate = bookingDate,
                    amountMinor = amountMinor,
                    description = description,
                ),
            )

        private fun postLedgerTxn(
            user: User,
            date: LocalDate,
            bankAccount: Account,
            bankSide: SplitSide,
            amountMinor: Long,
            counter: Account,
        ): UUID {
            val counterSide = if (bankSide == SplitSide.DEBIT) SplitSide.CREDIT else SplitSide.DEBIT
            return manageLedger
                .createTransaction(
                    CreateTransactionDto(
                        txnDate = date,
                        currency = "EUR",
                        description = "ledger",
                        splits =
                            listOf(
                                CreateSplitDto(bankAccount.id(), bankSide.name, amountMinor),
                                CreateSplitDto(counter.id(), counterSide.name, amountMinor),
                            ),
                    ),
                    user,
                ).id
        }

        private fun transferDto(
            from: Account,
            to: Account,
            amountMinor: Long,
            description: String,
        ) = CreateTransactionDto(
            txnDate = today,
            currency = "EUR",
            description = description,
            splits =
                listOf(
                    CreateSplitDto(from.id(), SplitSide.CREDIT.name, amountMinor),
                    CreateSplitDto(to.id(), SplitSide.DEBIT.name, amountMinor),
                ),
        )

        /** The ledger transaction whose split on the draft's account carries its bank reference, once approved or linked. */
        private fun ledgerTxnIdOf(row: BankImportedTxn): UUID? =
            tx.execute {
                ledgerSplitRepository
                    .findAll()
                    .singleOrNull { it.externalRef == row.externalRef && it.account?.id == row.account?.id }
                    ?.transaction
                    ?.id
            }

        private fun splitsOf(ledgerTxnId: UUID): List<SplitView> =
            requireNotNull(
                tx.execute {
                    ledgerTxnRepository.findOneById(ledgerTxnId).orElseThrow().splits.map {
                        SplitView(requireNotNull(it.account?.id), it.side, it.amountMinor, it.categoryTag?.id)
                    }
                },
            )

        private fun Account.id(): UUID = requireNotNull(id)

        private fun BankImportedTxn.id(): UUID = requireNotNull(id)

        private fun CategoryTag.id(): UUID = requireNotNull(id)

        private data class SplitView(
            val accountId: UUID,
            val side: SplitSide,
            val amountMinor: Long,
            val categoryTagId: UUID?,
        )
    }
