package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.banking.BankProviderCredentials
import com.decrux.pocketr.api.entities.db.banking.BankProviderId
import com.decrux.pocketr.api.exceptions.BadRequestException
import com.decrux.pocketr.api.repositories.BankProviderCredentialsRepository
import com.decrux.pocketr.api.services.banking.provider.BankDataProvider
import com.decrux.pocketr.api.services.banking.provider.BankProviderException
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import tools.jackson.module.kotlin.jacksonObjectMapper
import tools.jackson.module.kotlin.readValue

/** Looks up the registered [BankDataProvider]s and reads and writes a user's JSON settings for them. */
@Component
class BankProviders(
    providers: List<BankDataProvider>,
    private val credentialsRepository: BankProviderCredentialsRepository,
) {
    private val providersById = providers.associateBy { it.id }
    private val mapper = jacksonObjectMapper()

    fun all(): List<BankDataProvider> = providersById.values.sortedBy { it.id }

    fun get(id: BankProviderId): BankDataProvider = providersById.getValue(id)

    fun settingsOf(
        userId: Long,
        provider: BankProviderId,
    ): Map<String, String>? =
        credentialsRepository
            .findByOwnerUserIdAndProvider(userId, provider)
            ?.let { mapper.readValue<Map<String, String>>(it.settings) }

    /** The provider with the user's settings. Throws a 400 when it is not set up. */
    fun getWithSettings(
        userId: Long,
        provider: BankProviderId,
    ): Pair<BankDataProvider, Map<String, String>> =
        get(provider) to (settingsOf(userId, provider) ?: throw BadRequestException("Bank sync is not set up"))

    /** Best effort: a provider failure is only logged. Makes an HTTP call, so never call it inside a transaction. */
    fun deleteSessionQuietly(
        provider: BankDataProvider,
        settings: Map<String, String>,
        sessionId: String,
    ) {
        try {
            provider.deleteSession(settings, sessionId)
        } catch (ex: BankProviderException) {
            logger.warn("Deleting bank session failed with code {}", ex.code)
        } catch (_: RuntimeException) {
            logger.warn("Deleting bank session failed")
        }
    }

    fun save(
        userId: Long,
        provider: BankProviderId,
        settings: Map<String, String>,
    ) {
        credentialsRepository.save(
            BankProviderCredentials(ownerUserId = userId, provider = provider, settings = mapper.writeValueAsString(settings)),
        )
    }

    fun delete(
        userId: Long,
        provider: BankProviderId,
    ) {
        credentialsRepository.findByOwnerUserIdAndProvider(userId, provider)?.let(credentialsRepository::delete)
    }

    private companion object {
        private val logger = LoggerFactory.getLogger(BankProviders::class.java)
    }
}

internal fun requireUserId(user: User): Long = requireNotNull(user.userId) { "User ID must not be null" }
