package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.banking.BankAccount
import com.decrux.pocketr.api.entities.db.banking.BankConnection
import com.decrux.pocketr.api.entities.db.banking.BankProviderCredentials
import com.decrux.pocketr.api.entities.db.ledger.Currency
import com.decrux.pocketr.api.entities.dtos.BankAccountChoiceDto
import com.decrux.pocketr.api.entities.dtos.BankAccountChoicesDto
import com.decrux.pocketr.api.entities.dtos.BankCallbackDto
import com.decrux.pocketr.api.entities.dtos.CreateAccountDto
import com.decrux.pocketr.api.entities.dtos.PairBankAccountDto
import com.decrux.pocketr.api.entities.dtos.PairBankAccountsDto
import com.decrux.pocketr.api.exceptions.BadRequestException
import com.decrux.pocketr.api.repositories.AccountRepository
import com.decrux.pocketr.api.repositories.BankAccountRepository
import com.decrux.pocketr.api.repositories.BankConnectionRepository
import com.decrux.pocketr.api.repositories.BankProviderCredentialsRepository
import com.decrux.pocketr.api.repositories.CurrencyRepository
import com.decrux.pocketr.api.repositories.UserRepository
import com.decrux.pocketr.api.services.account.ManageAccount
import com.decrux.pocketr.api.services.banking.provider.BankDataProvider
import com.decrux.pocketr.api.services.banking.provider.ProviderAccount
import com.decrux.pocketr.api.services.banking.provider.ProviderAccounts
import com.decrux.pocketr.api.services.banking.provider.ProviderSession
import com.decrux.pocketr.api.services.banking.provider.PsuHeaders
import com.decrux.pocketr.api.testsupport.UsePostgresDb
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.mock.web.MockHttpSession
import org.springframework.transaction.PlatformTransactionManager
import java.time.Instant
import java.util.UUID

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@UsePostgresDb
@DisplayName("Bank account pairing")
class BankAccountPairingIntegrationTest
    @Autowired
    constructor(
        private val bankConnectionRepository: BankConnectionRepository,
        private val bankAccountRepository: BankAccountRepository,
        private val credentialsRepository: BankProviderCredentialsRepository,
        private val accountRepository: AccountRepository,
        private val currencyRepository: CurrencyRepository,
        private val userRepository: UserRepository,
        private val manageAccount: ManageAccount,
        transactionManager: PlatformTransactionManager,
    ) {
        private val provider = mock(BankDataProvider::class.java).also { `when`(it.id).thenReturn(PROVIDER) }
        private val service =
            ManageBankConnectionsImpl(
                BankProviders(listOf(provider), credentialsRepository),
                bankConnectionRepository,
                bankAccountRepository,
                accountRepository,
                manageAccount,
                transactionManager,
            )
        private val session = MockHttpSession()
        private lateinit var owner: User
        private lateinit var otherUser: User
        private lateinit var connectionId: UUID

        @BeforeEach
        fun setUp() {
            currencyRepository.save(Currency(code = "EUR", minorUnit = 2, name = "Euro", symbol = "€"))
            currencyRepository.save(Currency(code = "USD", minorUnit = 2, name = "US Dollar", symbol = "$"))
            owner = saveUser()
            otherUser = saveUser()
            credentialsRepository.save(BankProviderCredentials(requireNotNull(owner.userId), PROVIDER, "{}"))
            connectionId = requireNotNull(saveConnection(owner).id)
        }

        /** Leftover rows would block the account cleanup of other test classes on the same database. */
        @AfterEach
        fun cleanState() {
            bankAccountRepository.deleteAll()
            bankConnectionRepository.deleteAll()
            credentialsRepository.deleteAll()
            listOf(owner, otherUser).forEach {
                accountRepository.deleteAll(accountRepository.findByOwnerUserId(requireNotNull(it.userId)))
                userRepository.delete(it)
            }
        }

        @Test
        @DisplayName(
            "a reconnect keeps each pairing by key and currency, and drops accounts the bank no longer shares",
        )
        fun reconnectRecognisesAccounts() {
            reconnect(
                bankAccount("uid-1", "key-shared"),
                bankAccount("uid-2", "key-other"),
                bankAccount("uid-3", "key-shared", "USD"),
                bankAccount("uid-4", "key-archived"),
                bankAccount("uid-0", "key-gone"),
            )
            pairNew("uid-1" to "Main", "uid-2" to "Savings", "uid-3" to "Dollars", "uid-4" to "Archived", "uid-0" to "Gone")
            manageAccount.archiveAccount(storedAccountIds().getValue("Archived"), owner)

            val accounts =
                reconnect(
                    bankAccount("uid-5", "key-archived"),
                    bankAccount("uid-6", "key-shared", "USD"),
                    bankAccount("uid-7", "key-other"),
                    bankAccount("uid-8", "key-unknown"),
                    bankAccount("uid-9", "key-shared"),
                ).accounts

            val ids = storedAccountIds()
            assertEquals(
                listOf(null, ids["Dollars"], ids["Savings"], null, ids["Main"]),
                accounts.map { it.accountId },
            )
            assertEquals(
                mapOf("uid-9" to "Main", "uid-7" to "Savings", "uid-6" to "Dollars", "uid-5" to "Archived"),
                bankAccountRepository.findAllByConnectionIdIn(listOf(connectionId)).associate { it.providerAccountUid to it.account?.name },
            )
        }

        @Test
        @DisplayName("accounts can be added and removed later without a new bank sign-in, down to none")
        fun accountsCanChangeLater() {
            reconnect(bankAccount("uid-1", "key-1"), bankAccount("uid-2", "key-2"))
            pairNew("uid-1" to "Main")
            val sessionId = bankConnectionRepository.findById(connectionId).orElseThrow().sessionId
            `when`(provider.fetchAccounts(emptyMap(), sessionId, PSU))
                .thenReturn(ProviderAccounts(listOf(bankAccount("uid-1", "key-1"), bankAccount("uid-2", "key-2"))))

            val offered = service.listAccounts(connectionId, owner, session, PSU).accounts
            assertEquals(listOf(storedAccountIds()["Main"], null), offered.map { it.accountId })
            pairNew("uid-2" to "Savings")
            assertEquals(listOf("uid-2"), storedState().second)

            pairNew()
            assertEquals(emptyList<String>(), storedState().second)
            assertEquals(setOf("Main", "Savings"), storedAccountIds().keys)
        }

        @Test
        @DisplayName("a paired account the bank fails on keeps its pairing on save and can be removed; an unpaired one is left out")
        fun failingAccountKeepsPairing() {
            reconnect(bankAccount("uid-1", "key-1"), bankAccount("uid-2", "key-2"), bankAccount("uid-3", "key-3"))
            pairNew("uid-1" to "Main", "uid-2" to "Blocked")
            val stored = storedState()
            `when`(provider.fetchAccounts(emptyMap(), stored.third, PSU))
                .thenReturn(ProviderAccounts(listOf(bankAccount("uid-1", "key-1")), setOf("uid-2", "uid-3")))

            val offered = service.listAccounts(connectionId, owner, session, PSU).accounts
            assertEquals(listOf("uid-1" to false, "uid-2" to true), offered.map { it.uid to it.unavailable })

            pairExisting(offered)
            assertEquals(stored, storedState())
            assertEquals(
                setOf("key-1", "key-2"),
                bankAccountRepository.findAllByConnectionIdIn(listOf(connectionId)).map { it.providerAccountKey }.toSet(),
            )

            pairExisting(offered.take(1))
            assertEquals(listOf("uid-1"), storedState().second)
        }

        @Test
        @DisplayName("only accounts paired through the same user's other connections are reported as taken")
        fun takenAccountsAreFromOwnOtherConnections() {
            reconnect(bankAccount("uid-1", "key-1"))
            pairNew("uid-1" to "Main")
            val taken = pairThroughNewConnection(owner)
            pairThroughNewConnection(otherUser)

            assertEquals(listOf(taken), reconnect(bankAccount("uid-2", "key-1")).takenAccountIds)
        }

        @Test
        @DisplayName("a duplicate name for a new account is explained and changes nothing")
        fun duplicateNameChangesNothing() {
            reconnect(bankAccount("uid-1", "key-1"), bankAccount("uid-2", "key-2"))
            pairNew("uid-1" to "Main")
            reconnect(bankAccount("uid-3", "key-1"), bankAccount("uid-4", "key-2"))
            val stored = storedState()

            listOf(
                arrayOf("uid-3" to "Everyday", "uid-4" to "Main"),
                arrayOf("uid-3" to "Everyday", "uid-4" to " Everyday "),
            ).forEach { names ->
                val ex = assertThrows(BadRequestException::class.java) { pairNew(*names) }

                assertEquals("An account named \"${names.last().second.trim()}\" already exists", ex.message)
                assertEquals(stored, storedState())
            }

            // The list is still offered, so the user can correct the name and save again.
            pairNew("uid-3" to "Everyday", "uid-4" to "Other")
        }

        private fun saveUser() = userRepository.save(User(password = "encoded", email = "bank-${UUID.randomUUID()}@test.com"))

        private fun saveConnection(user: User) =
            bankConnectionRepository.save(
                BankConnection(
                    owner = user,
                    provider = PROVIDER,
                    bankName = "Bank",
                    bankCountry = "BG",
                    sessionId = "session-0",
                    validUntil = Instant.parse("2026-04-01T00:00:00Z"),
                ),
            )

        private fun pairThroughNewConnection(user: User): UUID {
            val accountId = manageAccount.createAccount(CreateAccountDto("Elsewhere", "ASSET", "EUR"), user).id
            val account = accountRepository.findById(accountId).orElseThrow()
            bankAccountRepository.save(BankAccount(null, saveConnection(user), account, "uid", "key"))
            return accountId
        }

        private fun bankAccount(
            uid: String,
            key: String,
            currency: String = "EUR",
        ) = ProviderAccount(uid, key, "Current", currency, null)

        private fun reconnect(vararg accounts: ProviderAccount): BankAccountChoicesDto {
            session.setAttribute(
                ManageBankConnectionsImpl.PENDING_AUTH_ATTRIBUTE,
                PendingBankAuth("state", PROVIDER, "Bank", "BG", connectionId),
            )
            `when`(provider.createSession(emptyMap(), "code"))
                .thenReturn(ProviderSession("session-${UUID.randomUUID()}", Instant.parse("2026-08-01T00:00:00Z"), accounts.toList()))
            return service.completeCallback(BankCallbackDto("code", "state"), owner, session)
        }

        private fun pairNew(vararg nameByUid: Pair<String, String>) {
            val accounts = nameByUid.map { (uid, name) -> PairBankAccountDto(uid, newAccountName = name) }
            service.pairAccounts(connectionId, PairBankAccountsDto(accounts), owner, session)
        }

        private fun pairExisting(choices: List<BankAccountChoiceDto>) {
            val accounts = choices.map { PairBankAccountDto(it.uid, accountId = it.accountId) }
            service.pairAccounts(connectionId, PairBankAccountsDto(accounts), owner, session)
        }

        private fun storedAccountIds(): Map<String, UUID> =
            accountRepository.findByOwnerUserId(requireNotNull(owner.userId)).associate { it.name to requireNotNull(it.id) }

        private fun storedState() =
            Triple(
                storedAccountIds(),
                bankAccountRepository.findAllByConnectionIdIn(listOf(connectionId)).map { it.providerAccountUid },
                bankConnectionRepository.findById(connectionId).orElseThrow().sessionId,
            )

        private companion object {
            const val PROVIDER = "ENABLE_BANKING"
            val PSU = PsuHeaders("127.0.0.1", null, null, null, null)
        }
    }
