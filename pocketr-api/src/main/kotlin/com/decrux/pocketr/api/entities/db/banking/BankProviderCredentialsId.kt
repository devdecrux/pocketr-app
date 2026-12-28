package com.decrux.pocketr.api.entities.db.banking

import java.io.Serializable

data class BankProviderCredentialsId(
    var ownerUserId: Long? = null,
    var provider: BankProviderId = BankProviderId.ENABLE_BANKING,
) : Serializable
