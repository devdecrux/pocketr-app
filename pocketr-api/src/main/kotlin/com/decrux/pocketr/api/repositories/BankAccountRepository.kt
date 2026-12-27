package com.decrux.pocketr.api.repositories

import com.decrux.pocketr.api.entities.db.banking.BankAccount
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository
import java.util.UUID

@Repository
interface BankAccountRepository : JpaRepository<BankAccount, UUID> {
    /** Sync and the connection listing read these associations of every row; fetching them here avoids N+1 selects. */
    @EntityGraph(attributePaths = ["connection", "connection.owner", "account", "account.currency"])
    fun findAllByConnectionIdIn(connectionIds: Collection<UUID>): List<BankAccount>

    fun findByAccountId(accountId: UUID): BankAccount?

    fun deleteAllByConnectionId(connectionId: UUID)
}
