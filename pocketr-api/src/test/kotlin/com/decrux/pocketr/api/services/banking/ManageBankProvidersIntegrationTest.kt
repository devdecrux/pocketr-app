package com.decrux.pocketr.api.services.banking

import com.decrux.pocketr.api.entities.db.auth.User
import com.decrux.pocketr.api.entities.db.banking.BankProviderId
import com.decrux.pocketr.api.entities.dtos.UpdateBankProviderDto
import com.decrux.pocketr.api.repositories.BankProviderCredentialsRepository
import com.decrux.pocketr.api.repositories.UserRepository
import com.decrux.pocketr.api.testsupport.UsePostgresDb
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.util.UUID

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@UsePostgresDb
@DisplayName("ManageBankProviders integration")
class ManageBankProvidersIntegrationTest
    @Autowired
    constructor(
        private val manageBankProviders: ManageBankProviders,
        private val credentialsRepository: BankProviderCredentialsRepository,
        private val userRepository: UserRepository,
    ) {
        private val redirectUrl = "https://app.example.com/banking/callback"
        private val keyPem = BankTestKeys.pkcs8Pem()

        @AfterEach
        fun cleanState() {
            credentialsRepository.deleteAll()
        }

        private fun persistUser(): User =
            userRepository.save(User(password = "encoded-password", email = "bank-${UUID.randomUUID()}@test.com"))

        @Test
        @DisplayName("the real Enable Banking provider is listed as not configured for a fresh user")
        fun freshUserSeesEnableBankingNotConfigured() {
            val providers = manageBankProviders.list(persistUser())

            val enableBanking = providers.single { it.provider == BankProviderId.ENABLE_BANKING }
            assertFalse(enableBanking.configured)
            assertTrue(enableBanking.settings.isEmpty())
        }

        @Test
        @DisplayName("settings survive a database round trip, are never listed with the key, and the key is kept when omitted")
        fun settingsRoundTripWithoutTheKey() {
            val user = persistUser()
            val update = mapOf("applicationId" to "app-1", "redirectUrl" to redirectUrl, "privateKeyPem" to keyPem)

            manageBankProviders.update(BankProviderId.ENABLE_BANKING, UpdateBankProviderDto(update), user)
            manageBankProviders.update(BankProviderId.ENABLE_BANKING, UpdateBankProviderDto(update + ("privateKeyPem" to null)), user)

            val listed = manageBankProviders.list(user).single { it.provider == BankProviderId.ENABLE_BANKING }
            assertTrue(listed.configured)
            assertEquals(mapOf("applicationId" to "app-1", "redirectUrl" to redirectUrl), listed.settings)
            assertFalse(jacksonObjectMapper().writeValueAsString(listed).contains("PRIVATE KEY"))
            val storedJson =
                credentialsRepository
                    .findByOwnerUserIdAndProvider(
                        requireNotNull(user.userId),
                        BankProviderId.ENABLE_BANKING,
                    )?.settings
            assertTrue(requireNotNull(storedJson).contains("PRIVATE KEY"))
        }

        @Test
        @DisplayName("deleting a provider removes the stored settings")
        fun deleteRemovesSettings() {
            val user = persistUser()
            val update = mapOf("applicationId" to "app-1", "redirectUrl" to redirectUrl, "privateKeyPem" to keyPem)
            manageBankProviders.update(BankProviderId.ENABLE_BANKING, UpdateBankProviderDto(update), user)

            manageBankProviders.delete(BankProviderId.ENABLE_BANKING, user)

            assertFalse(manageBankProviders.list(user).single { it.provider == BankProviderId.ENABLE_BANKING }.configured)
        }
    }
