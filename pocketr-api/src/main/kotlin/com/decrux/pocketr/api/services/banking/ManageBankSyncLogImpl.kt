package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.dtos.BankSyncLogEntryDto
import com.decrux.pocketr.api.entities.dtos.PagedDto
import com.decrux.pocketr.api.exceptions.NotFoundException
import com.decrux.pocketr.api.repositories.BankTxnSyncLogRepository
import com.decrux.pocketr.api.services.pageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Service
class ManageBankSyncLogImpl(
    private val bankTxnSyncLogRepository: BankTxnSyncLogRepository,
) : ManageBankSyncLog {
    @Transactional(readOnly = true)
    override fun list(
        user: User,
        page: Int,
        size: Int,
    ): PagedDto<BankSyncLogEntryDto> {
        val newestFirst = Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.ASC, "id"))
        val entries =
            bankTxnSyncLogRepository.findAllByOwnerUserId(requireUserId(user), pageRequest(page, size, newestFirst))
        return PagedDto(
            content =
                entries.content.map {
                    BankSyncLogEntryDto(requireNotNull(it.id), it.type, it.reason, it.bankName, it.data, it.createdAt)
                },
            page = entries.number,
            size = entries.size,
            totalElements = entries.totalElements,
            totalPages = entries.totalPages,
        )
    }

    @Transactional
    override fun delete(
        id: UUID,
        user: User,
    ) {
        if (bankTxnSyncLogRepository.deleteByIdAndOwnerUserId(id, requireUserId(user)) == 0L) {
            throw NotFoundException("Sync log entry not found")
        }
    }
}
