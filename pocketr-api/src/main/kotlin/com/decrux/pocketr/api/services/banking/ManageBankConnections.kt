package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.banking.BankProviderId
import com.decrux.pocketr.api.entities.dtos.BankAccountChoicesDto
import com.decrux.pocketr.api.entities.dtos.BankCallbackDto
import com.decrux.pocketr.api.entities.dtos.BankConnectionDto
import com.decrux.pocketr.api.entities.dtos.BankDto
import com.decrux.pocketr.api.entities.dtos.InitiateBankConnectionDto
import com.decrux.pocketr.api.entities.dtos.PairBankAccountDto
import com.decrux.pocketr.api.services.banking.provider.PsuHeaders
import jakarta.servlet.http.HttpSession
import java.util.UUID

interface ManageBankConnections {
    fun listBanks(
        provider: BankProviderId,
        country: String,
        user: User,
    ): List<BankDto>

    fun listConnections(user: User): List<BankConnectionDto>

    /** Returns the URL of the bank's sign-in page. */
    fun initiateConnection(
        dto: InitiateBankConnectionDto,
        user: User,
        session: HttpSession,
    ): String

    /** Returns the URL of the bank's sign-in page. */
    fun initiateReconnect(
        connectionId: UUID,
        user: User,
        session: HttpSession,
    ): String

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
        pairings: List<PairBankAccountDto>,
        user: User,
        session: HttpSession,
    ): BankConnectionDto

    fun disconnect(
        connectionId: UUID,
        user: User,
    )
}
