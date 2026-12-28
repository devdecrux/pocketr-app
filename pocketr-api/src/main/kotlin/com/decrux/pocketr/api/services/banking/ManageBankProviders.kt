package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.banking.BankProviderId
import com.decrux.pocketr.api.entities.dtos.BankProviderDto
import com.decrux.pocketr.api.entities.dtos.UpdateBankProviderDto

interface ManageBankProviders {
    /** Every registered provider with whether the caller has set it up. */
    fun list(user: User): List<BankProviderDto>

    /**
     * Saves the caller's settings for [provider]. The connections stay, whatever changes: one the provider no
     * longer accepts is marked as expired when it is next used, and can be reconnected.
     */
    fun update(
        provider: BankProviderId,
        dto: UpdateBankProviderDto,
        user: User,
    ): BankProviderDto

    /** Deletes the caller's settings for [provider] and the caller's connections of that provider. */
    fun delete(
        provider: BankProviderId,
        user: User,
    )
}
