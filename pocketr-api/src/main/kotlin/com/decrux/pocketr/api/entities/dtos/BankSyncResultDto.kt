package com.decrux.pocketr.api.entities.dtos

/**
 * [failedBanks] holds the names of the banks that could not be synced completely. [notImportedCount] is the number of
 * transactions this sync added to the sync log.
 */
data class BankSyncResultDto(
    val failedBanks: List<String>,
    val notImportedCount: Int,
)
