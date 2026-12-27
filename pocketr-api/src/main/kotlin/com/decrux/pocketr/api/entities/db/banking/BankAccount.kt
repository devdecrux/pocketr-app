package com.decrux.pocketr.api.entities.db.banking

import com.decrux.pocketr.api.entities.db.ledger.Account
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ForeignKey
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.Index
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import org.hibernate.annotations.OnDelete
import org.hibernate.annotations.OnDeleteAction
import java.util.UUID

@Entity
@Table(
    name = "bank_account",
    indexes = [Index(name = "idx_bank_account_connection", columnList = "connection_id")],
    uniqueConstraints = [UniqueConstraint(name = "uk_bank_account_account", columnNames = ["account_id"])],
)
class BankAccount(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,
    @ManyToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "connection_id", nullable = false, foreignKey = ForeignKey(name = "fk_bank_account_connection"))
    var connection: BankConnection? = null,
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "account_id", nullable = false, foreignKey = ForeignKey(name = "fk_bank_account_account"))
    var account: Account? = null,
    @Column(name = "provider_account_uid", nullable = false)
    var providerAccountUid: String = "",
    /** Identifies the bank account across provider sessions, unlike [providerAccountUid]. Must never be logged. */
    @Column(name = "provider_account_key", nullable = false, columnDefinition = "TEXT")
    var providerAccountKey: String = "",
)
