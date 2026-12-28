package com.decrux.pocketr.api.entities.db.banking

import com.decrux.pocketr.api.entities.db.auth.User
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.ForeignKey
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import java.time.Instant
import java.util.UUID

@Entity
@Table(
    name = "bank_connection",
    indexes = [Index(name = "idx_bank_connection_owner", columnList = "owner_user_id")],
)
class BankConnection(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_user_id", nullable = false, foreignKey = ForeignKey(name = "fk_bank_connection_owner"))
    var owner: User? = null,
    @Enumerated(EnumType.STRING)
    @Column(name = "provider", nullable = false, length = 64)
    var provider: BankProviderId = BankProviderId.ENABLE_BANKING,
    @Column(name = "bank_name", nullable = false)
    var bankName: String = "",
    @Column(name = "bank_country", nullable = false, length = 2)
    var bankCountry: String = "",
    @Column(name = "session_id", nullable = false)
    var sessionId: String = "",
    @Column(name = "valid_until", nullable = false)
    var validUntil: Instant = Instant.now(),
)
