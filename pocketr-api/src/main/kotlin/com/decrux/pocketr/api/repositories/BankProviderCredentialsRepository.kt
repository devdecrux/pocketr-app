package com.decrux.pocketr.api.repositories

import com.decrux.pocketr.api.entities.db.banking.BankProviderCredentials
import com.decrux.pocketr.api.entities.db.banking.BankProviderCredentialsId
import com.decrux.pocketr.api.entities.db.banking.BankProviderId
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

@Repository
interface BankProviderCredentialsRepository : JpaRepository<BankProviderCredentials, BankProviderCredentialsId> {
    fun findByOwnerUserIdAndProvider(
        ownerUserId: Long,
        provider: BankProviderId,
    ): BankProviderCredentials?
}
