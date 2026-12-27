package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.dtos.BankAccountChoicesDto
import com.decrux.pocketr.api.entities.dtos.BankAuthUrlDto
import com.decrux.pocketr.api.entities.dtos.BankCallbackDto
import com.decrux.pocketr.api.entities.dtos.BankConnectionDto
import com.decrux.pocketr.api.entities.dtos.BankDto
import com.decrux.pocketr.api.entities.dtos.PairBankAccountsDto
import com.decrux.pocketr.api.entities.dtos.StartBankConnectionDto
import com.decrux.pocketr.api.services.banking.provider.PsuHeaders
import jakarta.servlet.http.HttpSession
import java.util.UUID

interface ManageBankConnections {
    fun listCountries(
        provider: String,
        user: User,
    ): List<String>

    fun listBanks(
        provider: String,
        country: String,
        user: User,
    ): List<BankDto>

    fun listConnections(user: User): List<BankConnectionDto>

    fun startConnection(
        dto: StartBankConnectionDto,
        user: User,
        session: HttpSession,
    ): BankAuthUrlDto

    fun startReconnect(
        connectionId: UUID,
        user: User,
        session: HttpSession,
    ): BankAuthUrlDto

    fun completeCallback(
        dto: BankCallbackDto,
        user: User,
        session: HttpSession,
    ): BankAccountChoicesDto

    /** Asks the bank for the connection's accounts; Pocketr does not store them. */
    fun listAccounts(
        connectionId: UUID,
        user: User,
        session: HttpSession,
        psu: PsuHeaders,
    ): BankAccountChoicesDto

    /** Replaces the pairings of the connection: bank accounts left out are no longer imported. */
    fun pairAccounts(
        connectionId: UUID,
        dto: PairBankAccountsDto,
        user: User,
        session: HttpSession,
    ): BankConnectionDto

    fun disconnect(
        connectionId: UUID,
        user: User,
    )
}
