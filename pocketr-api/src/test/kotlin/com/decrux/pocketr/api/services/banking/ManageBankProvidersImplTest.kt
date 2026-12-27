package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.banking.BankConnection
import com.decrux.pocketr.api.entities.db.banking.BankProviderCredentials
import com.decrux.pocketr.api.entities.dtos.UpdateBankProviderDto
import com.decrux.pocketr.api.exceptions.BadRequestException
import com.decrux.pocketr.api.repositories.BankConnectionRepository
import com.decrux.pocketr.api.repositories.BankProviderCredentialsRepository
import com.decrux.pocketr.api.services.banking.provider.BankDataProvider
import com.decrux.pocketr.api.services.banking.provider.BankProviderErrorCode
import com.decrux.pocketr.api.services.banking.provider.BankProviderException
import com.decrux.pocketr.api.services.banking.provider.ProviderAccounts
import com.decrux.pocketr.api.services.banking.provider.ProviderBank
import com.decrux.pocketr.api.services.banking.provider.ProviderSession
import com.decrux.pocketr.api.services.banking.provider.ProviderTransaction
import com.decrux.pocketr.api.services.banking.provider.PsuHeaders
import com.decrux.pocketr.api.services.banking.provider.enablebanking.EnableBankingClient
import com.decrux.pocketr.api.services.banking.provider.enablebanking.EnableBankingJwtSigner
import com.decrux.pocketr.api.services.banking.provider.enablebanking.EnableBankingSettings
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.SimpleTransactionStatus
import tools.jackson.module.kotlin.jacksonObjectMapper
import tools.jackson.module.kotlin.readValue
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

@DisplayName("ManageBankProvidersImpl")
class ManageBankProvidersImplTest {
    private val eb = EnableBankingClient.PROVIDER_ID
    private val other = "OTHER"
    private val stored = mutableMapOf<Pair<Long, String>, BankProviderCredentials>()
    private val connections = mutableListOf<BankConnection>()
    private val deletedSessions = mutableListOf<Pair<Map<String, String>, String>>()

    private val enableBanking = FakeEnableBanking()
    private val otherProvider = FakeOtherProvider()
    private lateinit var service: ManageBankProvidersImpl

    private val user = User(userId = 1L, password = "x", email = "alice@example.com")
    private val otherUser = User(userId = 2L, password = "x", email = "bob@example.com")
    private val keyPem = BankTestKeys.pkcs8Pem()
    private val redirectUrl = "https://app.example.com/banking/callback"

    @BeforeEach
    fun setUp() {
        val credentialsRepository =
            mock(BankProviderCredentialsRepository::class.java) { call ->
                when (call.method.name) {
                    "findByOwnerUserIdAndProvider" -> {
                        stored[(call.arguments[0] as Long) to (call.arguments[1] as String)]
                    }

                    "save" -> {
                        val entity = call.arguments[0] as BankProviderCredentials
                        stored[requireNotNull(entity.ownerUserId) to entity.provider] = entity
                        entity
                    }

                    "delete" -> {
                        val entity = call.arguments[0] as BankProviderCredentials
                        stored.remove(requireNotNull(entity.ownerUserId) to entity.provider)
                        null
                    }

                    else -> {
                        null
                    }
                }
            }
        val connectionRepository =
            mock(BankConnectionRepository::class.java) { call ->
                when (call.method.name) {
                    "findAllByOwnerUserIdAndProvider" -> {
                        connections.filter { it.owner?.userId == call.arguments[0] && it.provider == call.arguments[1] }
                    }

                    "deleteAll" -> {
                        connections.removeAll((call.arguments[0] as Iterable<*>).toSet())
                        null
                    }

                    else -> {
                        null
                    }
                }
            }
        val transactionManager =
            mock(PlatformTransactionManager::class.java) { call ->
                if (call.method.name == "getTransaction") SimpleTransactionStatus() else null
            }
        service =
            ManageBankProvidersImpl(
                BankProviders(listOf(otherProvider, enableBanking), credentialsRepository),
                connectionRepository,
                transactionManager,
            )
    }

    private fun settingsUpdate(
        applicationId: String = "app-1",
        redirect: String = redirectUrl,
        key: String? = keyPem,
    ) = UpdateBankProviderDto(mapOf("applicationId" to applicationId, "redirectUrl" to redirect, "privateKeyPem" to key))

    private fun update(
        applicationId: String = "app-1",
        redirect: String = redirectUrl,
        key: String? = keyPem,
        caller: User = user,
    ) = service.update(eb, settingsUpdate(applicationId, redirect, key), caller)

    private fun connection(
        owner: User,
        sessionId: String,
        provider: String = eb,
    ) = BankConnection(id = UUID.randomUUID(), owner = owner, provider = provider, sessionId = sessionId).also { connections.add(it) }

    private fun storedSettings(
        userId: Long,
        provider: String,
    ): Map<String, String> = jacksonObjectMapper().readValue(stored.getValue(userId to provider).settings)

    @Test
    @DisplayName("a fresh user sees every registered provider as not configured")
    fun freshUserHasNothingConfigured() {
        val providers = service.list(user)

        assertEquals(listOf(eb, other), providers.map { it.provider })
        assertTrue(providers.none { it.configured })
        assertTrue(providers.all { it.settings.isEmpty() })
    }

    @Test
    @DisplayName("saving stores the settings, and the response and the list never carry the key")
    fun savedSettingsAreExposedWithoutTheKey() {
        val result = update()

        assertTrue(result.configured)
        assertEquals(mapOf("applicationId" to "app-1", "redirectUrl" to redirectUrl), result.settings)
        assertEquals(keyPem, storedSettings(1L, eb).getValue("privateKeyPem"))
        assertFalse(result.toString().contains("PRIVATE KEY"))
        assertFalse(service.list(user).toString().contains("PRIVATE KEY"))
    }

    @Test
    @DisplayName("settings are per user and per provider")
    fun settingsAreNotShared() {
        update()

        assertTrue(service.list(user).single { it.provider == eb }.configured)
        assertFalse(service.list(otherUser).single { it.provider == eb }.configured)
        assertFalse(service.list(user).single { it.provider == other }.configured)
    }

    @Test
    @DisplayName("a changed application id, key or redirect url keeps the connections, and an omitted key keeps the stored one")
    fun updateKeepsConnections() {
        update()
        val connection = connection(user, "session-1")
        val newKey = BankTestKeys.pkcs8Pem()

        update(applicationId = "app-2", key = newKey)
        update(applicationId = "app-2", redirect = "https://other.example.com/banking/callback", key = null)

        assertEquals(
            mapOf(
                "applicationId" to "app-2",
                "privateKeyPem" to newKey,
                "redirectUrl" to "https://other.example.com/banking/callback",
            ),
            storedSettings(1L, eb),
        )
        assertEquals(listOf(connection), connections)
        assertTrue(deletedSessions.isEmpty())
    }

    @Test
    @DisplayName("a rejected update changes nothing")
    fun rejectedUpdateChangesNothing() {
        update()

        assertThrows(BadRequestException::class.java) { update(applicationId = "app-2", key = "garbage") }

        assertEquals("app-1", storedSettings(1L, eb).getValue("applicationId"))
    }

    @Test
    @DisplayName("delete removes the settings and the caller's connections of that provider only, even if the provider call fails")
    fun deleteRemovesOnlyThatProvider() {
        update()
        update(applicationId = "app-b", caller = otherUser)
        service.update(other, UpdateBankProviderDto(mapOf("token" to "t")), user)
        connection(user, "session-1")
        val foreign = connection(otherUser, "session-foreign")
        val otherProviderConnection = connection(user, "session-other", provider = other)
        enableBanking.failDeletes = true

        service.delete(eb, user)

        assertNull(stored[1L to eb])
        assertEquals(setOf(2L to eb, 1L to other), stored.keys)
        assertEquals(listOf(foreign, otherProviderConnection), connections)
        assertEquals(1, deletedSessions.size)
        assertEquals("session-1", deletedSessions.single().second)
    }

    private abstract inner class FakeProvider : BankDataProvider {
        var failDeletes = false

        override fun fetchAccounts(
            settings: Map<String, String>,
            sessionId: String,
            psu: PsuHeaders?,
        ): ProviderAccounts = error("unused")

        override fun deleteSession(
            settings: Map<String, String>,
            sessionId: String,
        ) {
            deletedSessions.add(settings to sessionId)
            if (failDeletes) throw BankProviderException(BankProviderErrorCode.OTHER, "boom")
        }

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

        override fun fetchBookedTransactions(
            settings: Map<String, String>,
            accountUid: String,
            dateFrom: LocalDate,
            dateTo: LocalDate,
            psu: PsuHeaders?,
        ): List<ProviderTransaction> = error("unused")
    }

    /** Uses the real Enable Banking settings rules; only the network calls are faked. */
    private inner class FakeEnableBanking : FakeProvider() {
        private val rules = EnableBankingSettings(EnableBankingJwtSigner())
        override val id = eb

        override fun mergeSettings(
            stored: Map<String, String>?,
            update: Map<String, String?>,
        ) = rules.merge(stored, update)

        override fun publicSettings(settings: Map<String, String>) = rules.publicView(settings)
    }

    private inner class FakeOtherProvider : FakeProvider() {
        override val id = other

        override fun mergeSettings(
            stored: Map<String, String>?,
            update: Map<String, String?>,
        ): Map<String, String> = update.mapNotNull { (key, value) -> value?.let { key to it } }.toMap()

        override fun publicSettings(settings: Map<String, String>): Map<String, String> = emptyMap()
    }
}
