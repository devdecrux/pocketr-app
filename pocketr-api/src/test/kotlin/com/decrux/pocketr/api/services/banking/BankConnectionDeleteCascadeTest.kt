package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.banking.BankAccount
import com.decrux.pocketr.api.entities.db.banking.BankConnection
import com.decrux.pocketr.api.entities.db.banking.BankProviderId
import com.decrux.pocketr.api.entities.db.ledger.Account
import com.decrux.pocketr.api.entities.db.ledger.Currency
import com.decrux.pocketr.api.repositories.BankConnectionRepository
import com.decrux.pocketr.api.testsupport.UseFlywayPostgresDb
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager
import java.time.Instant

@DataJpaTest
@UseFlywayPostgresDb
@DisplayName("Bank connection delete cascade")
class BankConnectionDeleteCascadeTest
    @Autowired
    constructor(
        private val bankConnectionRepository: BankConnectionRepository,
        private val testEntityManager: TestEntityManager,
    ) {
        @Test
        @DisplayName("deleting a connection removes its paired bank accounts and keeps the Pocketr account")
        fun deletesPairedBankAccounts() {
            val owner = testEntityManager.persistAndFlush(User(password = "encoded", email = "bank-cascade@example.com"))
            val currency = testEntityManager.persistAndFlush(Currency(code = "EUR", minorUnit = 2, name = "Euro"))
            val account = testEntityManager.persistAndFlush(Account(owner = owner, name = "Bank", currency = currency))
            val connection =
                testEntityManager.persistAndFlush(
                    BankConnection(
                        owner = owner,
                        provider = BankProviderId.ENABLE_BANKING,
                        bankName = "Bank",
                        bankCountry = "BG",
                        sessionId = "session-1",
                        validUntil = Instant.parse("2026-06-01T00:00:00Z"),
                    ),
                )
            val bankAccount =
                testEntityManager.persistAndFlush(
                    BankAccount(
                        connection = connection,
                        account = account,
                        providerAccountUid = "uid-1",
                    ),
                )
            testEntityManager.clear()

            bankConnectionRepository.deleteById(requireNotNull(connection.id))
            testEntityManager.flush()
            testEntityManager.clear()

            assertNull(testEntityManager.find(BankAccount::class.java, requireNotNull(bankAccount.id)))
            assertNotNull(testEntityManager.find(Account::class.java, requireNotNull(account.id)))
        }
    }
