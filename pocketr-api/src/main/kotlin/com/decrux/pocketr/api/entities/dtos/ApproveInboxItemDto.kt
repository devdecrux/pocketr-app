package com.decrux.pocketr.api.entities.dtos

import java.util.UUID

data class ApproveInboxItemDto(
    val id: UUID,
    val counterAccountId: UUID,
    val categoryTagId: UUID? = null,
)
