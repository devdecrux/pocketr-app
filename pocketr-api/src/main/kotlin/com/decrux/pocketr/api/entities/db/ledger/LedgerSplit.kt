package com.decrux.pocketr.api.entities.db.ledger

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
import org.hibernate.annotations.OnDelete
import org.hibernate.annotations.OnDeleteAction
import java.math.BigDecimal
import java.util.UUID

@Entity
@Table(
    name = "ledger_split",
    indexes = [
        Index(name = "idx_split_txn", columnList = "txn_id"),
        Index(name = "idx_split_account", columnList = "account_id"),
    ],
)
class LedgerSplit(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,
    @ManyToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "txn_id", nullable = false, foreignKey = ForeignKey(name = "fk_ledger_split_txn"))
    var transaction: LedgerTxn? = null,
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "account_id", nullable = false, foreignKey = ForeignKey(name = "fk_ledger_split_account"))
    var account: Account? = null,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var side: SplitSide = SplitSide.DEBIT,
    @Column(name = "amount_minor", nullable = false)
    var amountMinor: Long = 0,
    @Column(name = "exchange_rate", nullable = false, precision = 38, scale = 18)
    var exchangeRate: BigDecimal = BigDecimal.ONE,
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_tag_id", foreignKey = ForeignKey(name = "fk_ledger_split_category_tag"))
    var categoryTag: CategoryTag? = null,
    /** The bank's reference when this split is the bank side of an approved or linked import. Never set by the user. */
    @Column(name = "external_ref")
    var externalRef: String? = null,
)
