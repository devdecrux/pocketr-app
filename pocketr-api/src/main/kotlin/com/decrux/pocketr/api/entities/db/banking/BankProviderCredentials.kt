package com.decrux.pocketr.api.entities.db.banking

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.IdClass
import jakarta.persistence.Table

/**
 * A user's own settings for one bank data provider, as a JSON object. The settings can hold secrets
 * (e.g. a private key), stored as-is; they must never leave the server.
 */
@Entity
@Table(name = "bank_provider_credentials")
@IdClass(BankProviderCredentialsId::class)
class BankProviderCredentials(
    @Id
    @Column(name = "owner_user_id")
    var ownerUserId: Long? = null,
    @Id
    @Column(name = "provider", length = 64)
    var provider: String = "",
    @Column(name = "settings", nullable = false, columnDefinition = "text")
    var settings: String = "{}",
)
