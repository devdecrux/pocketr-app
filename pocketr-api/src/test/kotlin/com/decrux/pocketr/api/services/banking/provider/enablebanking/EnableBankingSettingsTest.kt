package com.decrux.pocketr.api.services.banking.provider.enablebanking

import com.decrux.pocketr.api.exceptions.BadRequestException
import com.decrux.pocketr.api.services.banking.BankTestKeys
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@DisplayName("EnableBankingSettings")
class EnableBankingSettingsTest {
    private val settings = EnableBankingSettings(EnableBankingJwtSigner())
    private val keyPem = BankTestKeys.pkcs8Pem()
    private val redirectUrl = "https://app.example.com/banking/callback"

    private fun update(
        applicationId: String? = "app-1",
        redirect: String? = redirectUrl,
        key: String? = keyPem,
    ) = mapOf("applicationId" to applicationId, "redirectUrl" to redirect, "privateKeyPem" to key)

    @Test
    @DisplayName("merge stores the three Enable Banking settings and ignores unknown keys")
    fun mergeStoresKnownKeysOnly() {
        val merged = settings.merge(null, update() + ("extra" to "x"))

        assertEquals(mapOf("applicationId" to "app-1", "privateKeyPem" to keyPem, "redirectUrl" to redirectUrl), merged)
    }

    @Test
    @DisplayName("the first save without a key is rejected; a blank or omitted key keeps the stored one")
    fun keyRequiredOnFirstSaveAndKeptAfterwards() {
        assertThrows(BadRequestException::class.java) { settings.merge(null, update(key = null)) }
        assertThrows(BadRequestException::class.java) { settings.merge(null, update(key = "  ")) }

        val stored = settings.merge(null, update())
        assertEquals(keyPem, settings.merge(stored, update(key = null))["privateKeyPem"])
        assertEquals(keyPem, settings.merge(stored, update(key = " "))["privateKeyPem"])
    }

    @Test
    @DisplayName("a PKCS#1 key is rejected with the openssl conversion hint")
    fun pkcs1KeyRejected() {
        val ex = assertThrows(BadRequestException::class.java) { settings.merge(null, update(key = BankTestKeys.pkcs1Pem())) }

        assertTrue(ex.message!!.contains("openssl pkcs8 -topk8 -nocrypt"))
    }

    @Test
    @DisplayName("garbage and oversized keys are rejected")
    fun invalidKeysRejected() {
        assertThrows(BadRequestException::class.java) { settings.merge(null, update(key = "not a pem")) }
        assertThrows(BadRequestException::class.java) {
            settings.merge(null, update(key = "-----BEGIN PRIVATE KEY-----\n" + "A".repeat(17 * 1024) + "\n-----END PRIVATE KEY-----"))
        }
    }

    @Test
    @DisplayName("a missing, blank or overlong application id is rejected")
    fun applicationIdValidated() {
        assertThrows(BadRequestException::class.java) { settings.merge(null, update(applicationId = null)) }
        assertThrows(BadRequestException::class.java) { settings.merge(null, update(applicationId = "  ")) }
        assertThrows(BadRequestException::class.java) { settings.merge(null, update(applicationId = "a".repeat(256))) }
    }

    @ParameterizedTest(name = "redirect url {0} is rejected")
    @ValueSource(
        strings = [
            "",
            "/banking/callback",
            "http://app.example.com/banking/callback",
            "http://localhost:5173/banking/callback",
            "ftp://app.example.com/banking/callback",
            "https://app.example.com/other",
            "https://app.example.com/banking/callback/extra",
            "https://user:pw@app.example.com/banking/callback",
            "https://app.example.com/banking/callback#frag",
            "https:///banking/callback",
            "not a url",
        ],
    )
    @DisplayName("redirect url must be an absolute https callback url")
    fun redirectUrlRejected(url: String) {
        assertThrows(BadRequestException::class.java) { settings.merge(null, update(redirect = url)) }
    }

    @ParameterizedTest(name = "redirect url {0} is accepted")
    @ValueSource(
        strings = [
            "https://app.example.com/banking/callback",
            "https://app.example.com/sub/banking/callback",
            "https://localhost:5173/banking/callback",
        ],
    )
    fun redirectUrlAccepted(url: String) {
        assertEquals(url, settings.merge(null, update(redirect = url))["redirectUrl"])
    }

    @Test
    @DisplayName("the settings without secrets never carry the private key")
    fun settingsWithoutSecretsHideKey() {
        val withoutSecrets = settings.settingsWithoutSecrets(settings.merge(null, update()))

        assertEquals(mapOf("applicationId" to "app-1", "redirectUrl" to redirectUrl), withoutSecrets)
        assertFalse(withoutSecrets.toString().contains("PRIVATE KEY"))
    }
}
