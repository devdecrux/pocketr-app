package com.decrux.pocketr.api.entities.db.banking

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.IdClass
import jakarta.persistence.Table

/**
 * A user's own settings for one bank data provider, as a JSON object. They contain the private key in plain text:
 * the API must never return it or log it.
 */
@Entity
@Table(name = "bank_provider_credentials")
@IdClass(BankProviderCredentialsId::class)
class BankProviderCredentials(
    @Id
    @Column(name = "owner_user_id")
    var ownerUserId: Long? = null,
    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "provider", length = 64)
    var provider: BankProviderId = BankProviderId.ENABLE_BANKING,
    @Column(name = "settings", nullable = false, columnDefinition = "text")
    var settings: String = "{}",
)
