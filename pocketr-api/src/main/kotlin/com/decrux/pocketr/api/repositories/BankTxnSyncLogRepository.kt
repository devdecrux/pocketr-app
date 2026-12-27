package com.decrux.pocketr.api.repositories

import com.decrux.pocketr.api.entities.db.banking.BankTxnSyncLog
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository
import java.util.UUID

@Repository
interface BankTxnSyncLogRepository : JpaRepository<BankTxnSyncLog, UUID> {
    fun findAllByOwnerUserId(
        ownerUserId: Long,
        pageable: Pageable,
    ): Page<BankTxnSyncLog>

    /** Returns the number of deleted rows. */
    fun deleteByIdAndOwnerUserId(
        id: UUID,
        ownerUserId: Long,
    ): Long
}
