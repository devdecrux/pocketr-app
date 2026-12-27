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
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.Instant
import java.util.UUID

/**
 * An audit record of a bank sync: every occurrence adds an entry, also a repeated one. What every entry has is a column; [data] holds only what differs
 * between the types. Not linked to the bank connection, so the log survives a disconnect.
 */
@Entity
@Table(
    name = "bank_txn_sync_log",
    indexes = [Index(name = "idx_bank_txn_sync_log_owner_created", columnList = "owner_user_id, created_at")],
)
class BankTxnSyncLog(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "owner_user_id", nullable = false, foreignKey = ForeignKey(name = "fk_bank_txn_sync_log_owner"))
    var owner: User? = null,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 64)
    var type: BankTxnSyncLogType = BankTxnSyncLogType.TXN_NOT_IMPORTED,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 64)
    var reason: BankTxnSyncLogReason = BankTxnSyncLogReason.INCOMPLETE,
    @Column(name = "bank_name", nullable = false)
    var bankName: String = "",
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    var data: Map<String, String> = emptyMap(),
    @Column(name = "created_at", nullable = false)
    var createdAt: Instant = Instant.now(),
)

enum class BankTxnSyncLogType {
    TXN_NOT_IMPORTED,
}

enum class BankTxnSyncLogReason {
    /** No usable date, amount, currency or direction. */
    INCOMPLETE,

    /** The bank sent no reference of its own. */
    NO_REFERENCE,

    /** Not the currency of the account. */
    OTHER_CURRENCY,

    /** More decimals than the currency has. */
    INVALID_AMOUNT,
}
