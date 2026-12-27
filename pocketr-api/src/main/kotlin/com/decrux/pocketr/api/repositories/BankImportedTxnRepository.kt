package com.decrux.pocketr.api.repositories

import com.decrux.pocketr.api.entities.db.banking.BankImportedTxn
import jakarta.persistence.LockModeType
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import java.time.LocalDate
import java.util.UUID

@Repository
interface BankImportedTxnRepository : JpaRepository<BankImportedTxn, UUID> {
    /**
     * Inserts a draft unless the bank transaction is already known. Returns 1 when inserted, 0 when it is already
     * a draft (`(account_id, external_ref)`) or a ledger split on the account carries that `external_ref`.
     */
    @Modifying
    @Query(
        value =
            "INSERT INTO bank_imported_txn " +
                "(id, account_id, external_ref, booking_date, amount_minor, description) " +
                "SELECT :id, :accountId, :externalRef, :bookingDate, :amountMinor, :description " +
                "WHERE NOT EXISTS (" +
                "SELECT 1 FROM ledger_split s WHERE s.account_id = :accountId AND s.external_ref = :externalRef) " +
                "ON CONFLICT (account_id, external_ref) DO NOTHING",
        nativeQuery = true,
    )
    fun insertIfUnknown(
        @Param("id") id: UUID,
        @Param("accountId") accountId: UUID,
        @Param("externalRef") externalRef: String,
        @Param("bookingDate") bookingDate: LocalDate,
        @Param("amountMinor") amountMinor: Long,
        @Param("description") description: String,
    ): Int

    @EntityGraph(attributePaths = ["account", "account.currency"])
    fun findAllByAccountOwnerUserId(
        userId: Long,
        pageable: Pageable,
    ): Page<BankImportedTxn>

    /**
     * Row-locks the user's rows (sorted, deadlock-safe) so concurrent approve/link/reject calls on the same draft
     * serialize. Not a derived query: that joins with LEFT JOIN, which cannot be locked, so Hibernate would read first
     * and lock in a second, unordered query. Only the drafts are locked, not their accounts.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
        """
        SELECT txn
        FROM BankImportedTxn txn
        JOIN txn.account account
        WHERE txn.id IN :ids
          AND account.owner.userId = :userId
        ORDER BY txn.id
        """,
    )
    fun findAndLockOwned(
        ids: Collection<UUID>,
        userId: Long,
    ): List<BankImportedTxn>
}
