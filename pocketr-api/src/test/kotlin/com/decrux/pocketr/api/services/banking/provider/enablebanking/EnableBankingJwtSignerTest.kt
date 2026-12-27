package com.decrux.pocketr.api.services.banking.provider.enablebanking

import com.decrux.pocketr.api.services.banking.BankTestKeys
import com.decrux.pocketr.api.services.banking.provider.BankProviderException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import tools.jackson.module.kotlin.jacksonObjectMapper
import tools.jackson.module.kotlin.readValue
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.Signature
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64

@DisplayName("EnableBankingJwtSigner")
class EnableBankingJwtSignerTest {
    private val keyPair: KeyPair = BankTestKeys.generate()
    private val start: Instant = Instant.parse("2026-01-01T00:00:00Z")
    private val signer = EnableBankingJwtSigner(Clock.fixed(start, ZoneOffset.UTC))

    @Test
    fun signsRs256TokenWithExpectedHeaderAndClaims() {
        val parts = signer.token("app-1", BankTestKeys.pkcs8Pem(keyPair)).split(".")

        assertEquals(3, parts.size)
        assertEquals(mapOf("typ" to "JWT", "alg" to "RS256", "kid" to "app-1"), json(parts[0]))
        assertEquals(
            mapOf(
                "iss" to "enablebanking.com",
                "aud" to "api.enablebanking.com",
                "iat" to start.epochSecond.toInt(),
                "exp" to (start.epochSecond + 3600).toInt(),
            ),
            json(parts[1]),
        )
        assertTrue(verifies(parts))
    }

    @Test
    fun rejectsPkcs1PemKeysWithConversionHint() {
        val ex =
            assertThrows(BankProviderException::class.java) {
                signer.validate(BankTestKeys.pkcs1Pem(keyPair))
            }

        assertTrue(ex.message!!.contains("openssl pkcs8 -topk8 -nocrypt"))
    }

    @Test
    fun rejectsGarbageKeys() {
        val garbage = "-----BEGIN PRIVATE KEY-----\nnot-a-key\n-----END PRIVATE KEY-----\n"

        assertThrows(BankProviderException::class.java) { signer.validate("plain text") }
        assertThrows(BankProviderException::class.java) { signer.token("app-1", garbage) }
    }

    private fun verifies(parts: List<String>): Boolean =
        Signature.getInstance("SHA256withRSA").run {
            initVerify(keyPair.public)
            update("${parts[0]}.${parts[1]}".toByteArray(StandardCharsets.US_ASCII))
            verify(Base64.getUrlDecoder().decode(parts[2]))
        }

    /** The JSON of a token part; key order is the encoder's business. */
    private fun json(part: String): Map<String, Any?> = jacksonObjectMapper().readValue(Base64.getUrlDecoder().decode(part))
}
