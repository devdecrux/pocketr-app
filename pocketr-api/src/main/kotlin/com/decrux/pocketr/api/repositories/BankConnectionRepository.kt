package com.decrux.pocketr.api.repositories

import com.decrux.pocketr.api.entities.db.banking.BankConnection
import com.decrux.pocketr.api.entities.db.banking.BankProviderId
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import java.time.Instant
import java.util.UUID

@Repository
interface BankConnectionRepository : JpaRepository<BankConnection, UUID> {
    fun findAllByOwnerUserIdOrderByBankNameAsc(ownerUserId: Long): List<BankConnection>

    fun findAllByOwnerUserIdAndProvider(
        ownerUserId: Long,
        provider: BankProviderId,
    ): List<BankConnection>

    fun findByIdAndOwnerUserId(
        id: UUID,
        ownerUserId: Long,
    ): BankConnection?

    fun findAllByValidUntilAfter(now: Instant): List<BankConnection>

    fun findAllByOwnerUserIdAndValidUntilAfter(
        ownerUserId: Long,
        now: Instant,
    ): List<BankConnection>

    /**
     * Ends the connection's access at [validUntil], but only while it still uses [sessionId]: a reconnect may have
     * replaced the session meanwhile. Returns the number of updated rows. Entities already loaded are not refreshed.
     */
    @Modifying
    @Query("UPDATE BankConnection c SET c.validUntil = :validUntil WHERE c.id = :id AND c.sessionId = :sessionId")
    fun expireSession(
        @Param("id") id: UUID,
        @Param("sessionId") sessionId: String,
        @Param("validUntil") validUntil: Instant,
    ): Int
}
