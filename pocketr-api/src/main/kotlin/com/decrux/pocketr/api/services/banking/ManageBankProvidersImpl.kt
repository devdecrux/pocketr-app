package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.banking.BankProviderId
import com.decrux.pocketr.api.entities.dtos.BankProviderDto
import com.decrux.pocketr.api.entities.dtos.UpdateBankProviderDto
import com.decrux.pocketr.api.repositories.BankConnectionRepository
import com.decrux.pocketr.api.services.banking.provider.BankDataProvider
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate

@Service
class ManageBankProvidersImpl(
    private val bankProviders: BankProviders,
    private val bankConnectionRepository: BankConnectionRepository,
    transactionManager: PlatformTransactionManager,
) : ManageBankProviders {
    private val transactionTemplate = TransactionTemplate(transactionManager)

    @Transactional(readOnly = true)
    override fun list(user: User): List<BankProviderDto> {
        val userId = requireUserId(user)
        return bankProviders.all().map { toDto(it, bankProviders.settingsOf(userId, it.id)) }
    }

    override fun update(
        provider: BankProviderId,
        dto: UpdateBankProviderDto,
        user: User,
    ): BankProviderDto {
        val userId = requireUserId(user)
        val bankProvider = bankProviders.get(provider)
        val merged = bankProvider.mergeSettings(bankProviders.settingsOf(userId, provider), dto.settings)
        bankProviders.save(userId, provider, merged)
        return toDto(bankProvider, merged)
    }

    override fun delete(
        provider: BankProviderId,
        user: User,
    ) {
        val userId = requireUserId(user)
        val bankProvider = bankProviders.get(provider)
        val existing = bankProviders.settingsOf(userId, provider)
        val endedSessionIds =
            transactionTemplate.execute {
                // The database cascade removes the paired bank accounts; imports and ledger data stay untouched.
                val connections = bankConnectionRepository.findAllByOwnerUserIdAndProvider(userId, provider)
                bankConnectionRepository.deleteAll(connections)
                bankProviders.delete(userId, provider)
                connections.map { it.sessionId }
            }
        // Only after the commit: a failed delete must leave the sessions usable.
        if (existing != null) endedSessionIds.forEach { bankProviders.deleteSessionQuietly(bankProvider, existing, it) }
    }

    private fun toDto(
        provider: BankDataProvider,
        settings: Map<String, String>?,
    ) = BankProviderDto(
        provider = provider.id,
        configured = settings != null,
        settings = settings?.let(provider::settingsWithoutSecrets).orEmpty(),
    )
}
