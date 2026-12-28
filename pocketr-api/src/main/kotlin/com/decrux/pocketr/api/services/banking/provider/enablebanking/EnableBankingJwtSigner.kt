package com.decrux.pocketr.api.services.banking.provider.enablebanking

import com.decrux.pocketr.api.services.banking.provider.BankProviderErrorCode
import com.decrux.pocketr.api.services.banking.provider.BankProviderException
import org.springframework.security.converter.RsaKeyConverters
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm
import org.springframework.security.oauth2.jwt.JwsHeader
import org.springframework.security.oauth2.jwt.JwtClaimsSet
import org.springframework.security.oauth2.jwt.JwtEncoderParameters
import org.springframework.security.oauth2.jwt.JwtEncodingException
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder
import org.springframework.stereotype.Component
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.interfaces.RSAPrivateCrtKey
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAPublicKeySpec
import java.time.Clock
import java.time.Duration

/**
 * Signs the short-lived RS256 JWT Enable Banking expects as a Bearer token, for the application id and
 * key of the calling user (unencrypted PKCS#8 PEM). Signing and PEM parsing are Spring Security's
 * ([NimbusJwtEncoder], [RsaKeyConverters]). The key is never logged.
 */
@Component
class EnableBankingJwtSigner(
    private val clock: Clock = Clock.systemUTC(),
) {
    fun token(
        applicationId: String,
        privateKeyPem: String,
    ): String {
        val key = parsePrivateKey(privateKeyPem)
        val now = clock.instant()
        val header =
            JwsHeader
                .with(SignatureAlgorithm.RS256)
                .type("JWT")
                .keyId(applicationId)
                .build()
        val claims =
            JwtClaimsSet
                .builder()
                .issuer(ISSUER)
                .audience(listOf(AUDIENCE))
                .issuedAt(now)
                .expiresAt(now.plus(TOKEN_TTL))
                .build()
        return try {
            NimbusJwtEncoder
                .withKeyPair(publicKeyOf(key), key)
                // The header's kid picks the signing key, so the key carries the same id.
                .jwkPostProcessor { it.keyID(applicationId) }
                .build()
                .encode(JwtEncoderParameters.from(header, claims))
                .tokenValue
        } catch (ex: JwtEncodingException) {
            throw BankProviderException(BankProviderErrorCode.OTHER, "Could not sign Enable Banking JWT", ex)
        }
    }

    /** Throws [BankProviderException] when the key is not an unencrypted PKCS#8 RSA PEM. */
    fun validate(privateKeyPem: String) {
        parsePrivateKey(privateKeyPem)
    }

    private fun parsePrivateKey(privateKeyPem: String): RSAPrivateKey {
        if (privateKeyPem.contains("BEGIN RSA PRIVATE KEY")) {
            throw misconfigured(
                "Enable Banking private key is PKCS#1 (BEGIN RSA PRIVATE KEY). Convert it with: " +
                    "openssl pkcs8 -topk8 -nocrypt -in key.pem -out key-pkcs8.pem",
            )
        }
        if (!privateKeyPem.contains("BEGIN PRIVATE KEY")) {
            throw misconfigured("Enable Banking private key must be an unencrypted PKCS#8 PEM (BEGIN PRIVATE KEY)")
        }
        val key =
            try {
                RsaKeyConverters.pkcs8().convert(privateKeyPem.byteInputStream(StandardCharsets.UTF_8))
            } catch (ex: IllegalArgumentException) {
                throw misconfigured("Enable Banking private key is not a valid unencrypted RSA key", ex)
            }
        return key ?: throw misconfigured("Enable Banking private key is not a valid unencrypted RSA key")
    }

    /** The signing JWK needs the public half; a PKCS#8 RSA key carries it (modulus and public exponent). */
    private fun publicKeyOf(key: RSAPrivateKey): RSAPublicKey {
        val crtKey = key as? RSAPrivateCrtKey ?: throw misconfigured("Enable Banking private key has no public exponent")
        return try {
            KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(crtKey.modulus, crtKey.publicExponent)) as RSAPublicKey
        } catch (ex: GeneralSecurityException) {
            throw misconfigured("Enable Banking private key is not a valid unencrypted RSA key", ex)
        }
    }

    private fun misconfigured(
        message: String,
        cause: Throwable? = null,
    ) = BankProviderException(BankProviderErrorCode.OTHER, message, cause)

    private companion object {
        const val ISSUER = "enablebanking.com"
        const val AUDIENCE = "api.enablebanking.com"
        val TOKEN_TTL: Duration = Duration.ofHours(1)
    }
}
