package com.decrux.pocketr.api.entities.db.banking

import com.decrux.pocketr.api.entities.db.ledger.Account
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.FetchType
import jakarta.persistence.ForeignKey
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.Table
import jakarta.persistence.UniqueConstraint
import java.time.LocalDate
import java.util.UUID

/**
 * A bank transaction waiting in the Inbox. The row exists only until the user approves, links or rejects it:
 * approving or linking moves [externalRef] to the ledger transaction, and every outcome deletes the row.
 */
@Entity
@Table(
    name = "bank_imported_txn",
    uniqueConstraints = [
        UniqueConstraint(name = "uk_bank_imported_txn_account_ref", columnNames = ["account_id", "external_ref"]),
    ],
)
class BankImportedTxn(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "account_id", nullable = false, foreignKey = ForeignKey(name = "fk_bank_imported_txn_account"))
    var account: Account? = null,
    @Column(name = "external_ref", nullable = false)
    var externalRef: String = "",
    @Column(name = "booking_date", nullable = false)
    var bookingDate: LocalDate = LocalDate.now(),
    @Column(name = "amount_minor", nullable = false)
    var amountMinor: Long = 0,
    @Column(nullable = false, columnDefinition = "text")
    var description: String = "",
)
