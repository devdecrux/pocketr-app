package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.banking.BankAccount
import com.decrux.pocketr.api.entities.db.banking.BankConnection
import com.decrux.pocketr.api.entities.db.banking.BankProviderCredentials
import com.decrux.pocketr.api.entities.db.ledger.Account
import com.decrux.pocketr.api.entities.db.ledger.AccountStatus
import com.decrux.pocketr.api.entities.db.ledger.AccountType
import com.decrux.pocketr.api.entities.db.ledger.Currency
import com.decrux.pocketr.api.entities.dtos.AccountDto
import com.decrux.pocketr.api.entities.dtos.BankCallbackDto
import com.decrux.pocketr.api.entities.dtos.CreateAccountDto
import com.decrux.pocketr.api.entities.dtos.PairBankAccountDto
import com.decrux.pocketr.api.entities.dtos.PairBankAccountsDto
import com.decrux.pocketr.api.entities.dtos.StartBankConnectionDto
import com.decrux.pocketr.api.exceptions.BadRequestException
import com.decrux.pocketr.api.exceptions.NotFoundException
import com.decrux.pocketr.api.repositories.AccountRepository
import com.decrux.pocketr.api.repositories.BankAccountRepository
import com.decrux.pocketr.api.repositories.BankConnectionRepository
import com.decrux.pocketr.api.repositories.BankProviderCredentialsRepository
import com.decrux.pocketr.api.services.account.ManageAccount
import com.decrux.pocketr.api.services.banking.provider.BankDataProvider
import com.decrux.pocketr.api.services.banking.provider.BankProviderErrorCode
import com.decrux.pocketr.api.services.banking.provider.BankProviderException
import com.decrux.pocketr.api.services.banking.provider.ProviderAccount
import com.decrux.pocketr.api.services.banking.provider.ProviderBank
import com.decrux.pocketr.api.services.banking.provider.ProviderSession
import com.decrux.pocketr.api.services.banking.provider.PsuHeaders
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.inOrder
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.mock.web.MockHttpSession
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionSystemException
import org.springframework.transaction.support.SimpleTransactionStatus
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Optional
import java.util.UUID

@DisplayName("ManageBankConnectionsImpl")
class ManageBankConnectionsImplTest {
    private lateinit var provider: BankDataProvider
    private lateinit var credentialsRepository: BankProviderCredentialsRepository
    private lateinit var connectionRepository: BankConnectionRepository
    private lateinit var bankAccountRepository: BankAccountRepository
    private lateinit var accountRepository: AccountRepository
    private lateinit var manageAccount: ManageAccount
    private lateinit var transactionManager: PlatformTransactionManager
    private lateinit var service: ManageBankConnectionsImpl
    private lateinit var session: MockHttpSession

    private val now = Instant.parse("2026-01-01T00:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val eur = Currency(code = "EUR", minorUnit = 2, name = "Euro")
    private val usd = Currency(code = "USD", minorUnit = 2, name = "US Dollar")
    private val user = User(userId = 1L, password = "x", email = "alice@example.com")
    private val settings =
        mapOf("applicationId" to "app-1", "privateKeyPem" to "pem-1", "redirectUrl" to "https://app.example.com/banking/callback")
    private val providerId = "ENABLE_BANKING"
    private val psu = PsuHeaders("127.0.0.1", null, null, null, null)
    private val transactionStatus = SimpleTransactionStatus()
    private val otherUser = User(userId = 2L, password = "x", email = "bob@example.com")

    @BeforeEach
    fun setUp() {
        provider = mock(BankDataProvider::class.java)
        `when`(provider.id).thenReturn(providerId)
        credentialsRepository = mock(BankProviderCredentialsRepository::class.java)
        connectionRepository = mock(BankConnectionRepository::class.java)
        bankAccountRepository = mock(BankAccountRepository::class.java)
        accountRepository = mock(AccountRepository::class.java)
        manageAccount = mock(ManageAccount::class.java)
        transactionManager = mock(PlatformTransactionManager::class.java)
        `when`(transactionManager.getTransaction(any())).thenReturn(transactionStatus)
        session = MockHttpSession()
        service =
            ManageBankConnectionsImpl(
                BankProviders(listOf(provider), credentialsRepository),
                connectionRepository,
                bankAccountRepository,
                accountRepository,
                manageAccount,
                transactionManager,
                clock,
            )

        `when`(credentialsRepository.findByOwnerUserIdAndProvider(1L, providerId))
            .thenReturn(BankProviderCredentials(1L, providerId, jacksonObjectMapper().writeValueAsString(settings)))
        `when`(provider.redirectUrl(settings)).thenReturn("https://app.example.com/banking/callback")
        `when`(provider.listBanks(settings, "BG")).thenReturn(listOf(ProviderBank("Test Bank", "BG", 7_776_000L)))
        `when`(provider.startAuthorization(anySettings(), anyString(), anyString(), anyInstant(), anyString()))
            .thenReturn("https://bank.example.com/auth")
        `when`(connectionRepository.save(any(BankConnection::class.java))).thenAnswer { invocation ->
            val connection = invocation.getArgument<BankConnection>(0)
            if (connection.id == null) connection.id = UUID.randomUUID()
            connection
        }
        `when`(bankAccountRepository.save(any(BankAccount::class.java))).thenAnswer { it.getArgument<BankAccount>(0) }
    }

    private fun anySettings(): Map<String, String> {
        any(Map::class.java)
        return settings
    }

    private fun anyInstant(): Instant {
        any(Instant::class.java)
        return Instant.EPOCH
    }

    private fun providerSession(
        sessionId: String = "session-1",
        vararg accounts: ProviderAccount = arrayOf(ProviderAccount("uid-1", "key-1", "Main", "EUR", "•••• 1234")),
    ) = ProviderSession(sessionId, now.plusSeconds(7_776_000L), accounts.toList())

    private fun startAndGetState(connectionId: UUID? = null): String {
        if (connectionId == null) {
            service.startConnection(StartBankConnectionDto(providerId, "Test Bank", "BG"), user, session)
        } else {
            service.startReconnect(connectionId, user, session)
        }
        return (session.getAttribute(ManageBankConnectionsImpl.PENDING_AUTH_ATTRIBUTE) as PendingBankAuth).state
    }

    private fun connection(
        id: UUID = UUID.randomUUID(),
        sessionId: String = "session-1",
    ) = BankConnection(
        id = id,
        owner = user,
        provider = providerId,
        bankName = "Test Bank",
        bankCountry = "BG",
        sessionId = sessionId,
        validUntil = now.plusSeconds(1000),
    )

    private fun ownedAccount(
        currency: Currency = eur,
        type: AccountType = AccountType.ASSET,
        status: AccountStatus = AccountStatus.ACTIVE,
        owner: User = user,
    ): Account {
        val account =
            Account(id = UUID.randomUUID(), owner = owner, name = "Checking", type = type, currency = currency, status = status)
        `when`(accountRepository.findById(account.id!!)).thenReturn(Optional.of(account))
        return account
    }

    private fun prepareOfferedAccounts(connection: BankConnection): UUID {
        val id = connection.id!!
        `when`(connectionRepository.findByIdAndOwnerUserId(id, 1L)).thenReturn(connection)
        session.setAttribute(
            ManageBankConnectionsImpl.OFFERED_ACCOUNTS_ATTRIBUTE,
            OfferedBankAccounts(
                id,
                connection.sessionId,
                arrayListOf(OfferedBankAccount("uid-1", "key-1", "EUR"), OfferedBankAccount("uid-2", "key-2", "EUR")),
            ),
        )
        return id
    }

    private fun pair(
        connectionId: UUID,
        vararg items: PairBankAccountDto,
    ) = service.pairAccounts(connectionId, PairBankAccountsDto(items.toList()), user, session)

    @Test
    @DisplayName("start stores a random pending state and builds validUntil from the bank's maximum consent validity")
    fun startStoresState() {
        val state = startAndGetState()

        assertTrue(state.length >= 43)
        verify(provider).startAuthorization(
            settings,
            "Test Bank",
            "BG",
            now.plusSeconds(7_776_000L),
            state,
        )
    }

    @Test
    @DisplayName("start explains a redirect URL the provider does not allow")
    fun startRedirectUriNotAllowed() {
        `when`(provider.startAuthorization(anySettings(), anyString(), anyString(), anyInstant(), anyString()))
            .thenThrow(BankProviderException(BankProviderErrorCode.REDIRECT_URI_NOT_ALLOWED, "not allowed"))

        val ex =
            assertThrows(BadRequestException::class.java) {
                service.startConnection(StartBankConnectionDto(providerId, "Test Bank", "BG"), user, session)
            }
        assertTrue(ex.message!!.contains("https://app.example.com/banking/callback"))
        assertNull(session.getAttribute(ManageBankConnectionsImpl.PENDING_AUTH_ATTRIBUTE))
    }

    @Test
    @DisplayName("start passes other provider failures through")
    fun startOtherProviderFailure() {
        `when`(provider.startAuthorization(anySettings(), anyString(), anyString(), anyInstant(), anyString()))
            .thenThrow(BankProviderException(BankProviderErrorCode.OTHER, "boom"))

        assertThrows(BankProviderException::class.java) {
            service.startConnection(StartBankConnectionDto(providerId, "Test Bank", "BG"), user, session)
        }
    }

    @Test
    @DisplayName("start rejects an unknown bank")
    fun startUnknownBank() {
        assertThrows(BadRequestException::class.java) {
            service.startConnection(StartBankConnectionDto(providerId, "Nope", "BG"), user, session)
        }
        assertNull(session.getAttribute(ManageBankConnectionsImpl.PENDING_AUTH_ATTRIBUTE))
    }

    @Test
    @DisplayName("callback state is single-use, the provider is called only once")
    fun stateIsSingleUse() {
        val state = startAndGetState()
        `when`(provider.createSession(settings, "code-1")).thenReturn(providerSession())

        val result = service.completeCallback(BankCallbackDto("code-1", state), user, session)
        assertEquals(1, result.accounts.size)

        assertThrows(BadRequestException::class.java) {
            service.completeCallback(BankCallbackDto("code-1", state), user, session)
        }
        verify(provider, times(1)).createSession(anySettings(), anyString())
    }

    @Test
    @DisplayName("callback with a wrong state is rejected before the provider is called, and the current attempt can still finish")
    fun wrongStateRejected() {
        val state = startAndGetState()

        assertThrows(BadRequestException::class.java) {
            service.completeCallback(BankCallbackDto("code-1", "forged"), user, session)
        }
        verify(provider, never()).createSession(anySettings(), anyString())
        verify(connectionRepository, never()).save(any(BankConnection::class.java))

        `when`(provider.createSession(settings, "code-1")).thenReturn(providerSession())
        assertEquals(1, service.completeCallback(BankCallbackDto("code-1", state), user, session).accounts.size)
    }

    @Test
    @DisplayName("state is consumed even when the provider fails")
    fun stateConsumedOnProviderFailure() {
        val state = startAndGetState()
        `when`(provider.createSession(settings, "code-1")).thenThrow(BankProviderException(BankProviderErrorCode.OTHER, "boom"))

        assertThrows(BadRequestException::class.java) {
            service.completeCallback(BankCallbackDto("code-1", state), user, session)
        }
        assertThrows(BadRequestException::class.java) {
            service.completeCallback(BankCallbackDto("code-1", state), user, session)
        }
        verify(provider, times(1)).createSession(anySettings(), anyString())
    }

    @Test
    @DisplayName("new connection is inserted and its accounts are offered for pairing")
    fun callbackCreatesConnection() {
        val state = startAndGetState()
        `when`(provider.createSession(settings, "code-1")).thenReturn(providerSession())

        val result = service.completeCallback(BankCallbackDto("code-1", state), user, session)

        assertEquals(
            OfferedBankAccounts(result.connectionId, "session-1", arrayListOf(OfferedBankAccount("uid-1", "key-1", "EUR"))),
            session.getAttribute(ManageBankConnectionsImpl.OFFERED_ACCOUNTS_ATTRIBUTE),
        )
        verify(provider, never()).deleteSession(anySettings(), anyString())
    }

    @Test
    @DisplayName("reconnect of a connection removed meanwhile is a 404 and creates no provider session")
    fun reconnectOfRemovedConnection() {
        val existing = connection()
        val id = existing.id!!
        `when`(connectionRepository.findByIdAndOwnerUserId(id, 1L)).thenReturn(existing, null)
        val state = startAndGetState(id)

        assertThrows(NotFoundException::class.java) {
            service.completeCallback(BankCallbackDto("code-1", state), user, session)
        }
        assertNull(session.getAttribute(ManageBankConnectionsImpl.PENDING_AUTH_ATTRIBUTE))
        verify(provider, never()).createSession(anySettings(), anyString())
    }

    @Test
    @DisplayName("reconnect moves the connection to the new session and only then ends the old one")
    fun reconnectSwapsSession() {
        val existing = connection(sessionId = "old-session")
        val id = existing.id!!
        `when`(connectionRepository.findByIdAndOwnerUserId(id, 1L)).thenReturn(existing)
        `when`(provider.createSession(settings, "code-2")).thenReturn(providerSession(sessionId = "new-session"))
        val state = startAndGetState(id)

        val result = service.completeCallback(BankCallbackDto("code-2", state), user, session)

        assertEquals(id, result.connectionId)
        assertEquals("new-session", existing.sessionId)
        inOrder(transactionManager, provider).apply {
            verify(transactionManager).commit(transactionStatus)
            verify(provider).deleteSession(settings, "old-session")
        }
    }

    @Test
    @DisplayName("listing the accounts of an ended session expires the connection and asks for a reconnect")
    fun listAccountsOfEndedSession() {
        val conn = connection()
        `when`(connectionRepository.findByIdAndOwnerUserId(conn.id!!, 1L)).thenReturn(conn)
        `when`(
            provider.fetchAccounts(settings, "session-1", psu),
        ).thenThrow(BankProviderException(BankProviderErrorCode.SESSION_ENDED, "ended"))

        assertThrows(BadRequestException::class.java) { service.listAccounts(conn.id!!, user, session, psu) }

        verify(connectionRepository).expireSession(conn.id!!, "session-1", now)
    }

    @Test
    @DisplayName("a list offered before a reconnect cannot be saved")
    fun pairingRejectsOutdatedList() {
        val conn = connection()
        val id = prepareOfferedAccounts(conn)
        conn.sessionId = "newer-session"

        assertThrows(BadRequestException::class.java) { pair(id, PairBankAccountDto("uid-1", newAccountName = "Main")) }
        verify(bankAccountRepository, never()).deleteAllByConnectionId(id)
    }

    @Test
    @DisplayName("a failed commit never ends the provider session in use")
    fun failedCommitKeepsProviderSession() {
        val conn = connection(sessionId = "old-session")
        val id = conn.id!!
        `when`(connectionRepository.findByIdAndOwnerUserId(id, 1L)).thenReturn(conn)
        `when`(provider.createSession(settings, "code-2")).thenReturn(providerSession(sessionId = "new-session"))
        val state = startAndGetState(id)
        doThrow(TransactionSystemException("commit failed")).`when`(transactionManager).commit(transactionStatus)

        assertThrows(TransactionSystemException::class.java) {
            service.completeCallback(BankCallbackDto("code-2", state), user, session)
        }
        assertThrows(TransactionSystemException::class.java) { service.disconnect(id, user) }

        verify(provider, never()).deleteSession(anySettings(), anyString())
    }

    @Test
    @DisplayName("another user's connection is a 404 for reconnect, accounts, pairing and disconnect")
    fun foreignConnectionIsNotFound() {
        val foreignId = UUID.randomUUID()
        `when`(connectionRepository.findByIdAndOwnerUserId(foreignId, 2L)).thenReturn(connection(foreignId))

        assertThrows(NotFoundException::class.java) { service.startReconnect(foreignId, user, session) }
        assertThrows(NotFoundException::class.java) { service.listAccounts(foreignId, user, session, psu) }
        assertThrows(NotFoundException::class.java) {
            service.pairAccounts(foreignId, PairBankAccountsDto(emptyList()), user, session)
        }
        assertThrows(NotFoundException::class.java) { service.disconnect(foreignId, user) }
        verify(provider, never()).deleteSession(anySettings(), anyString())
        assertNotNull(otherUser.userId)
    }

    @Test
    @DisplayName("pairing needs an account list of the same connection")
    fun pairingRequiresPending() {
        val conn = connection()
        `when`(connectionRepository.findByIdAndOwnerUserId(conn.id!!, 1L)).thenReturn(conn)

        assertThrows(BadRequestException::class.java) {
            pair(conn.id!!, PairBankAccountDto("uid-1", newAccountName = "Main"))
        }
    }

    @Test
    @DisplayName("pairing rejects a uid that was not offered")
    fun pairingRejectsUnknownUid() {
        val id = prepareOfferedAccounts(connection())

        assertThrows(BadRequestException::class.java) {
            pair(id, PairBankAccountDto("uid-foreign", newAccountName = "Main"))
        }
        verify(bankAccountRepository, never()).deleteAllByConnectionId(id)
    }

    @Test
    @DisplayName("pairing rejects a currency mismatch")
    fun pairingRejectsCurrencyMismatch() {
        val id = prepareOfferedAccounts(connection())
        val usdAccount = ownedAccount(currency = usd)

        assertThrows(BadRequestException::class.java) {
            pair(id, PairBankAccountDto("uid-1", accountId = usdAccount.id))
        }
        verify(bankAccountRepository, never()).save(any(BankAccount::class.java))
    }

    @Test
    @DisplayName("pairing rejects an account linked to another connection but accepts one linked to this connection")
    fun pairingAccountLinkedElsewhere() {
        val id = prepareOfferedAccounts(connection())
        val account = ownedAccount()
        val otherConnection = connection()
        `when`(bankAccountRepository.findByAccountId(account.id!!))
            .thenReturn(
                BankAccount(id = UUID.randomUUID(), connection = otherConnection, account = account),
            )

        assertThrows(BadRequestException::class.java) {
            pair(id, PairBankAccountDto("uid-1", accountId = account.id))
        }

        `when`(bankAccountRepository.findByAccountId(account.id!!))
            .thenReturn(
                BankAccount(id = UUID.randomUUID(), connection = connection(id), account = account),
            )
        val result = pair(id, PairBankAccountDto("uid-1", accountId = account.id))
        assertEquals(account.name, result.accounts.single().accountName)
    }

    @Test
    @DisplayName("pairing rejects an account owned by someone else")
    fun pairingRejectsForeignAccount() {
        val id = prepareOfferedAccounts(connection())
        val foreign = ownedAccount(owner = otherUser)

        assertThrows(BadRequestException::class.java) {
            pair(id, PairBankAccountDto("uid-1", accountId = foreign.id))
        }
    }

    @Test
    @DisplayName("pairing rejects the same account used twice")
    fun pairingRejectsDuplicateAccount() {
        val id = prepareOfferedAccounts(connection())
        val account = ownedAccount()

        assertThrows(BadRequestException::class.java) {
            pair(
                id,
                PairBankAccountDto("uid-1", accountId = account.id),
                PairBankAccountDto("uid-2", accountId = account.id),
            )
        }
    }

    @Test
    @DisplayName("pairing requires exactly one of accountId and newAccountName")
    fun pairingRequiresExactlyOne() {
        val id = prepareOfferedAccounts(connection())
        val account = ownedAccount()

        assertThrows(BadRequestException::class.java) {
            pair(id, PairBankAccountDto("uid-1", accountId = account.id, newAccountName = "X"))
        }
        assertThrows(BadRequestException::class.java) {
            pair(id, PairBankAccountDto("uid-1", newAccountName = "  "))
        }
    }

    @Test
    @DisplayName("pairing may skip bank accounts and creates new accounts")
    fun pairingAllowsSkip() {
        val id = prepareOfferedAccounts(connection())
        val created = Account(id = UUID.randomUUID(), owner = user, name = "Main", type = AccountType.ASSET, currency = eur)
        val createdDto = AccountDto(created.id!!, 1L, "Main", "ASSET", "EUR", "ACTIVE", null, now)
        `when`(manageAccount.createAccount(CreateAccountDto("Main", "ASSET", "EUR"), user)).thenReturn(createdDto)
        `when`(accountRepository.findById(created.id!!)).thenReturn(Optional.of(created))

        val result = pair(id, PairBankAccountDto("uid-1", newAccountName = " Main "))

        assertEquals(1, result.accounts.size)
        assertEquals("Main", result.accounts.single().accountName)
        verify(bankAccountRepository).deleteAllByConnectionId(id)
        verify(bankAccountRepository).flush()
        verify(bankAccountRepository, times(1)).save(any(BankAccount::class.java))
    }

    @Test
    @DisplayName("disconnect ends the provider session with the caller's credentials and tolerates a provider failure")
    fun disconnectIsBestEffort() {
        val conn = connection(sessionId = "session-9")
        `when`(connectionRepository.findByIdAndOwnerUserId(conn.id!!, 1L)).thenReturn(conn)
        `when`(provider.deleteSession(settings, "session-9")).thenThrow(BankProviderException(BankProviderErrorCode.OTHER, "boom"))

        service.disconnect(conn.id!!, user)

        verify(connectionRepository).delete(conn)
        verify(provider).deleteSession(settings, "session-9")
    }

    @Test
    @DisplayName("listConnections marks connections as expired when validUntil is not after now")
    fun listMarksExpired() {
        val expired = connection().apply { validUntil = now }
        `when`(connectionRepository.findAllByOwnerUserIdOrderByBankNameAsc(1L)).thenReturn(listOf(expired))
        `when`(bankAccountRepository.findAllByConnectionIdIn(listOf(expired.id!!))).thenReturn(emptyList())

        assertTrue(service.listConnections(user).single().expired)
    }

    @Test
    @DisplayName("without saved settings every provider-backed action is a 400, while listing connections still works")
    fun requiresSettings() {
        val noSettings = User(userId = 2L, password = "x", email = "bob@example.com")
        val ownConnection = connection().apply { owner = noSettings }
        val connectionId = ownConnection.id!!
        `when`(connectionRepository.findAllByOwnerUserIdOrderByBankNameAsc(2L)).thenReturn(emptyList())
        `when`(connectionRepository.findByIdAndOwnerUserId(connectionId, 2L)).thenReturn(ownConnection)
        val pendingSession = MockHttpSession()
        pendingSession.setAttribute(
            ManageBankConnectionsImpl.PENDING_AUTH_ATTRIBUTE,
            PendingBankAuth("state", providerId, "Test Bank", "BG", null),
        )

        listOf(
            { service.listBanks(providerId, "BG", noSettings) },
            { service.startConnection(StartBankConnectionDto(providerId, "Test Bank", "BG"), noSettings, session) },
            { service.startReconnect(connectionId, noSettings, session) },
            { service.completeCallback(BankCallbackDto("code", "state"), noSettings, pendingSession) },
            { service.listAccounts(connectionId, noSettings, session, psu) },
            { service.disconnect(connectionId, noSettings) },
        ).forEach { action ->
            val ex = assertThrows(BadRequestException::class.java) { action() }
            assertEquals("Bank sync is not set up", ex.message)
        }
        assertTrue(service.listConnections(noSettings).isEmpty())
        verify(provider, never()).startAuthorization(anySettings(), anyString(), anyString(), anyInstant(), anyString())
    }

    @Test
    @DisplayName("an unknown provider is a 400 for listing banks and starting a connection")
    fun unknownProviderRejected() {
        assertThrows(BadRequestException::class.java) { service.listBanks("NOPE", "BG", user) }
        val ex =
            assertThrows(BadRequestException::class.java) {
                service.startConnection(StartBankConnectionDto("NOPE", "Test Bank", "BG"), user, session)
            }
        assertEquals("Unknown bank provider", ex.message)
        assertNull(session.getAttribute(ManageBankConnectionsImpl.PENDING_AUTH_ATTRIBUTE))
    }

    @Test
    @DisplayName("the pending authorization remembers the provider and the new connection stores it")
    fun providerCarriedThroughCallback() {
        val state = startAndGetState()
        assertEquals(providerId, (session.getAttribute(ManageBankConnectionsImpl.PENDING_AUTH_ATTRIBUTE) as PendingBankAuth).provider)
        `when`(provider.createSession(settings, "code-1")).thenReturn(providerSession())

        service.completeCallback(BankCallbackDto("code-1", state), user, session)

        val captor = ArgumentCaptor.forClass(BankConnection::class.java)
        verify(connectionRepository).save(captor.capture())
        assertEquals(providerId, captor.value.provider)
    }
}
