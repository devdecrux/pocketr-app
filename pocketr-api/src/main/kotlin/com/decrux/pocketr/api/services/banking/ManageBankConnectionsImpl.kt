package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.banking.BankAccount
import com.decrux.pocketr.api.entities.db.banking.BankConnection
import com.decrux.pocketr.api.entities.db.ledger.Account
import com.decrux.pocketr.api.entities.db.ledger.AccountStatus
import com.decrux.pocketr.api.entities.db.ledger.AccountType
import com.decrux.pocketr.api.entities.dtos.BankAccountChoiceDto
import com.decrux.pocketr.api.entities.dtos.BankAccountChoicesDto
import com.decrux.pocketr.api.entities.dtos.BankAuthUrlDto
import com.decrux.pocketr.api.entities.dtos.BankCallbackDto
import com.decrux.pocketr.api.entities.dtos.BankConnectionAccountDto
import com.decrux.pocketr.api.entities.dtos.BankConnectionDto
import com.decrux.pocketr.api.entities.dtos.BankDto
import com.decrux.pocketr.api.entities.dtos.CreateAccountDto
import com.decrux.pocketr.api.entities.dtos.PairBankAccountDto
import com.decrux.pocketr.api.entities.dtos.PairBankAccountsDto
import com.decrux.pocketr.api.entities.dtos.StartBankConnectionDto
import com.decrux.pocketr.api.exceptions.BadRequestException
import com.decrux.pocketr.api.exceptions.NotFoundException
import com.decrux.pocketr.api.repositories.AccountRepository
import com.decrux.pocketr.api.repositories.BankAccountRepository
import com.decrux.pocketr.api.repositories.BankConnectionRepository
import com.decrux.pocketr.api.services.account.ManageAccount
import com.decrux.pocketr.api.services.banking.provider.BankProviderErrorCode
import com.decrux.pocketr.api.services.banking.provider.BankProviderException
import com.decrux.pocketr.api.services.banking.provider.ProviderAccount
import com.decrux.pocketr.api.services.banking.provider.ProviderAccounts
import com.decrux.pocketr.api.services.banking.provider.ProviderSession
import com.decrux.pocketr.api.services.banking.provider.PsuHeaders
import jakarta.servlet.http.HttpSession
import org.slf4j.LoggerFactory
import org.springframework.security.crypto.keygen.Base64StringKeyGenerator
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.security.MessageDigest
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.UUID

@Service
class ManageBankConnectionsImpl(
    private val bankProviders: BankProviders,
    private val bankConnectionRepository: BankConnectionRepository,
    private val bankAccountRepository: BankAccountRepository,
    private val accountRepository: AccountRepository,
    private val manageAccount: ManageAccount,
    transactionManager: PlatformTransactionManager,
    private val clock: Clock = Clock.systemUTC(),
) : ManageBankConnections {
    private val transactionTemplate = TransactionTemplate(transactionManager)

    /** 32 random bytes (SecureRandom), URL-safe base64 without padding, for the OAuth-style `state`. */
    private val stateGenerator = Base64StringKeyGenerator(Base64.getUrlEncoder().withoutPadding(), STATE_BYTES)

    override fun listCountries(
        provider: String,
        user: User,
    ): List<String> {
        val (bankProvider, settings) = bankProviders.getWithSettings(requireUserId(user), provider)
        return bankProvider.listCountries(settings)
    }

    override fun listBanks(
        provider: String,
        country: String,
        user: User,
    ): List<BankDto> {
        val (bankProvider, settings) = bankProviders.getWithSettings(requireUserId(user), provider)
        return bankProvider
            .listBanks(settings, normalizeCountry(country))
            .map { BankDto(name = it.name) }
    }

    @Transactional(readOnly = true)
    override fun listConnections(user: User): List<BankConnectionDto> {
        val connections = bankConnectionRepository.findAllByOwnerUserIdOrderByBankNameAsc(requireUserId(user))
        if (connections.isEmpty()) return emptyList()
        val accountsByConnection =
            bankAccountRepository
                .findAllByConnectionIdIn(connections.map { requireNotNull(it.id) })
                .groupBy { requireNotNull(it.connection?.id) }
        val now = Instant.now(clock)
        return connections.map { connection ->
            toDto(connection, accountsByConnection[connection.id].orEmpty(), now)
        }
    }

    override fun startConnection(
        dto: StartBankConnectionDto,
        user: User,
        session: HttpSession,
    ): BankAuthUrlDto = startAuthorization(dto.provider, dto.bankName, dto.bankCountry, null, user, session)

    override fun startReconnect(
        connectionId: UUID,
        user: User,
        session: HttpSession,
    ): BankAuthUrlDto {
        val connection = findOwnedConnection(connectionId, user)
        return startAuthorization(connection.provider, connection.bankName, connection.bankCountry, connectionId, user, session)
    }

    override fun completeCallback(
        dto: BankCallbackDto,
        user: User,
        session: HttpSession,
    ): BankAccountChoicesDto {
        val userId = requireUserId(user)
        val pending = session.getAttribute(PENDING_AUTH_ATTRIBUTE) as? PendingBankAuth
        // The record stays on a mismatch: a callback page of an earlier attempt must not end the current one.
        if (pending == null || !stateMatches(pending.state, dto.state)) {
            throw BadRequestException("Invalid or expired bank authorization. Please sign in at the bank again")
        }
        // Single use: drop the record before any further processing, so it is gone even if the provider call fails.
        session.removeAttribute(PENDING_AUTH_ATTRIBUTE)
        if (dto.code.isBlank()) throw BadRequestException("Authorization code is required")

        val (bankProvider, settings) = bankProviders.getWithSettings(userId, pending.provider)
        // Before the provider call, so no provider session is created for a connection that is gone.
        val existing = pending.connectionId?.let { findOwnedConnection(it, user) }
        val replacedSessionId = existing?.sessionId
        val providerSession =
            try {
                bankProvider.createSession(settings, dto.code)
            } catch (ex: BankProviderException) {
                logger.warn("Bank session creation failed with code {}", ex.code)
                throw BadRequestException("The bank connection could not be completed. Please try again")
            }

        val connection =
            existing ?: BankConnection(
                owner = user,
                provider = pending.provider,
                bankName = pending.bankName,
                bankCountry = pending.bankCountry,
            )
        val saved = transactionTemplate.execute { saveSession(connection, providerSession) }
        // Only after the commit: until then the old provider session is still in use.
        if (replacedSessionId != null && replacedSessionId != providerSession.sessionId) {
            bankProviders.deleteSessionQuietly(bankProvider, settings, replacedSessionId)
        }
        return offerAccounts(saved, ProviderAccounts(providerSession.accounts), user, session)
    }

    /** Moves the connection and its pairings to a new provider session. An account the bank no longer shares is unpaired. */
    private fun saveSession(
        connection: BankConnection,
        providerSession: ProviderSession,
    ): BankConnection {
        connection.sessionId = providerSession.sessionId
        connection.validUntil = providerSession.validUntil
        val saved = bankConnectionRepository.save(connection)
        bankAccountRepository.findAllByConnectionIdIn(listOf(requireNotNull(saved.id))).forEach { paired ->
            val account = providerSession.accounts.singleOrNull { it.isPairedAs(paired) }
            if (account == null) bankAccountRepository.delete(paired) else paired.providerAccountUid = account.uid
        }
        return saved
    }

    override fun listAccounts(
        connectionId: UUID,
        user: User,
        session: HttpSession,
        psu: PsuHeaders,
    ): BankAccountChoicesDto {
        val connection = findOwnedConnection(connectionId, user)
        val (bankProvider, settings) = bankProviders.getWithSettings(requireUserId(user), connection.provider)
        val provided =
            try {
                bankProvider.fetchAccounts(settings, connection.sessionId, psu)
            } catch (ex: BankProviderException) {
                if (ex.code != BankProviderErrorCode.SESSION_ENDED) throw ex
                transactionTemplate.executeWithoutResult {
                    bankConnectionRepository.expireSession(connectionId, connection.sessionId, Instant.now(clock))
                }
                throw BadRequestException("The access to this bank has ended. Please reconnect it")
            }
        return offerAccounts(connection, provided, user, session)
    }

    /** Remembers the accounts for [pairAccounts] and describes them with their current pairing. */
    private fun offerAccounts(
        connection: BankConnection,
        provided: ProviderAccounts,
        user: User,
        session: HttpSession,
    ): BankAccountChoicesDto {
        val connectionId = requireNotNull(connection.id)
        val connectionIds =
            bankConnectionRepository.findAllByOwnerUserIdOrderByBankNameAsc(requireUserId(user)).map { requireNotNull(it.id) }
        val (own, taken) =
            bankAccountRepository.findAllByConnectionIdIn(connectionIds).partition { it.connection?.id == connectionId }
        val active = own.filter { it.account?.status == AccountStatus.ACTIVE }
        // A paired account the bank failed on stays in the list: left out, saving would end its import unnoticed.
        val failed = active.filter { it.providerAccountUid in provided.failedUids }
        val choices =
            provided.accounts.map { account ->
                BankAccountChoiceDto(
                    uid = account.uid,
                    name = account.name,
                    currency = account.currency,
                    maskedIdentifier = account.maskedIdentifier,
                    accountId = active.singleOrNull { account.isPairedAs(it) }?.account?.id,
                )
            } +
                failed.map {
                    val account = requireNotNull(it.account)
                    BankAccountChoiceDto(
                        uid = it.providerAccountUid,
                        name = account.name,
                        currency = requireNotNull(account.currency).code,
                        maskedIdentifier = null,
                        accountId = account.id,
                        unavailable = true,
                    )
                }
        val keys = provided.accounts.associate { it.uid to it.key } + failed.associate { it.providerAccountUid to it.providerAccountKey }
        session.setAttribute(
            OFFERED_ACCOUNTS_ATTRIBUTE,
            OfferedBankAccounts(
                connectionId,
                connection.sessionId,
                choices.mapTo(ArrayList()) { OfferedBankAccount(it.uid, keys.getValue(it.uid), it.currency) },
            ),
        )
        return BankAccountChoicesDto(
            connectionId = connectionId,
            bankName = connection.bankName,
            accounts = choices,
            takenAccountIds = taken.mapNotNull { it.account?.id },
        )
    }

    override fun pairAccounts(
        connectionId: UUID,
        dto: PairBankAccountsDto,
        user: User,
        session: HttpSession,
    ): BankConnectionDto {
        val connection = findOwnedConnection(connectionId, user)
        // A reconnect in another tab gives every bank account a new uid.
        val offered =
            (session.getAttribute(OFFERED_ACCOUNTS_ATTRIBUTE) as? OfferedBankAccounts)
                ?.takeIf { it.connectionId == connectionId && it.sessionId == connection.sessionId }
                ?: throw BadRequestException("The bank account list is out of date. Please open it again")
        return transactionTemplate.execute { savePairing(connection, offered, dto, user) }
    }

    /** Runs inside the pairing transaction; the DTO is built here because it reads lazy relations. */
    private fun savePairing(
        connection: BankConnection,
        offered: OfferedBankAccounts,
        dto: PairBankAccountsDto,
        user: User,
    ): BankConnectionDto {
        val connectionId = offered.connectionId

        val bankAccountByUid = offered.accounts.associateBy { it.uid }
        val requestedUids = dto.accounts.map { it.providerAccountUid }
        if (requestedUids.toSet().size != requestedUids.size) {
            throw BadRequestException("Duplicate bank account in request")
        }
        requestedUids.firstOrNull { it !in bankAccountByUid }?.let {
            throw BadRequestException("Unknown bank account: $it")
        }
        val existingAccountIds = dto.accounts.mapNotNull { it.accountId }
        if (existingAccountIds.toSet().size != existingAccountIds.size) {
            throw BadRequestException("The same account cannot be paired twice")
        }

        // Validate everything before creating any new account.
        val resolved =
            dto.accounts.map { item ->
                val currency = bankAccountByUid.getValue(item.providerAccountUid).currency
                val existing = item.accountId
                val newName = item.newAccountName
                when {
                    existing != null && newName == null -> {
                        ResolvedPairing(
                            item,
                            validateExistingAccount(existing, currency, connectionId, user),
                            null,
                        )
                    }

                    existing == null && !newName.isNullOrBlank() -> {
                        ResolvedPairing(item, null, newName)
                    }

                    else -> {
                        throw BadRequestException("Provide exactly one of accountId or newAccountName")
                    }
                }
            }

        bankAccountRepository.deleteAllByConnectionId(connectionId)
        // Deletes must hit the database before inserts, otherwise UNIQUE(account_id) can collide on re-pairing.
        bankAccountRepository.flush()

        val saved =
            resolved.map { entry ->
                val bankAccount = bankAccountByUid.getValue(entry.item.providerAccountUid)
                val account = entry.account ?: createAccount(entry.newAccountName.orEmpty(), bankAccount.currency, user)
                bankAccountRepository.save(
                    BankAccount(
                        connection = connection,
                        account = account,
                        providerAccountUid = bankAccount.uid,
                        providerAccountKey = bankAccount.key,
                    ),
                )
            }
        return toDto(connection, saved, Instant.now(clock))
    }

    override fun disconnect(
        connectionId: UUID,
        user: User,
    ) {
        val connection = findOwnedConnection(connectionId, user)
        val (bankProvider, settings) = bankProviders.getWithSettings(requireUserId(user), connection.provider)
        // The database cascade removes the paired bank accounts.
        transactionTemplate.executeWithoutResult { bankConnectionRepository.delete(connection) }
        // Only after the commit: a failed disconnect must leave the provider session usable.
        bankProviders.deleteSessionQuietly(bankProvider, settings, connection.sessionId)
    }

    private fun startAuthorization(
        provider: String,
        bankName: String,
        bankCountry: String,
        connectionId: UUID?,
        user: User,
        session: HttpSession,
    ): BankAuthUrlDto {
        val (bankProvider, settings) = bankProviders.getWithSettings(requireUserId(user), provider)
        val country = normalizeCountry(bankCountry)
        val bank =
            bankProvider
                .listBanks(settings, country)
                .firstOrNull { it.name == bankName && it.country == country }
                ?: throw BadRequestException("Unknown bank: $bankName")

        val validity = bank.maximumConsentValiditySeconds?.takeIf { it > 0 }?.let { Duration.ofSeconds(it) } ?: DEFAULT_CONSENT_VALIDITY
        val validUntil = Instant.now(clock).plus(validity)
        val state = stateGenerator.generateKey()
        val authUrl =
            try {
                bankProvider.startAuthorization(settings, bank.name, bank.country, validUntil, state)
            } catch (ex: BankProviderException) {
                if (ex.code != BankProviderErrorCode.REDIRECT_URI_NOT_ALLOWED) throw ex
                throw BadRequestException(
                    "The bank provider does not allow the redirect URL ${bankProvider.redirectUrl(settings)}. " +
                        "Register it in the provider's application settings, or change it in Pocketr's bank provider settings",
                )
            }
        session.setAttribute(
            PENDING_AUTH_ATTRIBUTE,
            PendingBankAuth(
                state = state,
                provider = provider,
                bankName = bank.name,
                bankCountry = bank.country,
                connectionId = connectionId,
            ),
        )
        return BankAuthUrlDto(authUrl = authUrl)
    }

    /** The key alone is not enough: accounts in several currencies can share one IBAN, and so one key. */
    private fun ProviderAccount.isPairedAs(paired: BankAccount): Boolean =
        key == paired.providerAccountKey && currency == paired.account?.currency?.code

    private fun validateExistingAccount(
        accountId: UUID,
        bankAccountCurrency: String,
        connectionId: UUID,
        user: User,
    ): Account {
        val account =
            accountRepository
                .findById(accountId)
                .orElse(null)
                ?.takeIf { it.owner?.userId == user.userId }
                ?: throw BadRequestException("Account not found: $accountId")
        if (account.status != AccountStatus.ACTIVE) throw BadRequestException("Account is not active: ${account.name}")
        if (account.type != AccountType.ASSET && account.type != AccountType.LIABILITY) {
            throw BadRequestException("Only asset or liability accounts can be paired: ${account.name}")
        }
        if (account.currency?.code != bankAccountCurrency) {
            throw BadRequestException("Currency mismatch for account: ${account.name}")
        }
        val linked = bankAccountRepository.findByAccountId(accountId)
        if (linked != null && linked.connection?.id != connectionId) {
            throw BadRequestException("Account is already linked to another bank connection: ${account.name}")
        }
        return account
    }

    private fun createAccount(
        name: String,
        currency: String,
        user: User,
    ): Account {
        val created =
            manageAccount.createAccount(
                CreateAccountDto(name = name.trim(), type = AccountType.ASSET.name, currency = currency),
                user,
            )
        return accountRepository.findById(created.id).orElseThrow { NotFoundException("Account not found") }
    }

    private fun findOwnedConnection(
        connectionId: UUID,
        user: User,
    ): BankConnection =
        bankConnectionRepository.findByIdAndOwnerUserId(connectionId, requireUserId(user))
            ?: throw NotFoundException("Bank connection not found")

    private fun toDto(
        connection: BankConnection,
        bankAccounts: List<BankAccount>,
        now: Instant,
    ): BankConnectionDto =
        BankConnectionDto(
            id = requireNotNull(connection.id),
            provider = connection.provider,
            bankName = connection.bankName,
            bankCountry = connection.bankCountry,
            validUntil = connection.validUntil,
            expired = connection.validUntil <= now,
            accounts =
                bankAccounts.map {
                    val account = requireNotNull(it.account)
                    BankConnectionAccountDto(
                        accountName = account.name,
                        currency = requireNotNull(account.currency).code,
                    )
                },
        )

    private fun stateMatches(
        expected: String,
        actual: String,
    ): Boolean = MessageDigest.isEqual(expected.toByteArray(Charsets.UTF_8), actual.toByteArray(Charsets.UTF_8))

    private fun normalizeCountry(country: String): String {
        val normalized = country.trim().uppercase()
        if (normalized.length != 2 || normalized.any { it !in 'A'..'Z' }) {
            throw BadRequestException("Invalid country code: $country")
        }
        return normalized
    }

    private data class ResolvedPairing(
        val item: PairBankAccountDto,
        val account: Account?,
        val newAccountName: String?,
    )

    companion object {
        internal const val PENDING_AUTH_ATTRIBUTE = "bankSync.pendingAuth"
        internal const val OFFERED_ACCOUNTS_ATTRIBUTE = "bankSync.offeredAccounts"
        private const val STATE_BYTES = 32
        private val DEFAULT_CONSENT_VALIDITY: Duration = Duration.ofDays(90)
        private val logger = LoggerFactory.getLogger(ManageBankConnectionsImpl::class.java)
    }
}
