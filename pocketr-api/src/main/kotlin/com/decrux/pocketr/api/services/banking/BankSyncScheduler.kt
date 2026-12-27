package com.decrux.pocketr.api.services.banking

import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

@Component
class BankSyncScheduler(
    private val bankSyncService: BankSyncService,
    @Value("\${pocketr.banking.sync.zone}") private val zone: ZoneId,
    private val clock: Clock = Clock.systemUTC(),
) {
    /** Syncs yesterday, as the calendar of the configured zone has it. */
    @Scheduled(
        cron = "\${pocketr.banking.sync.cron}",
        zone = "\${pocketr.banking.sync.zone}",
    )
    fun run() {
        bankSyncService.syncAll(LocalDate.now(clock.withZone(zone)).minusDays(1))
    }
}
