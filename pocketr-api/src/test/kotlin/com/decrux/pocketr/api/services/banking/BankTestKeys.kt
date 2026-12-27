package com.decrux.pocketr.api.services.banking

import java.security.KeyPair
import java.security.KeyPairGenerator
import java.util.Base64

/** Throwaway RSA keys for tests. */
object BankTestKeys {
    // SEQUENCE(4) + version(3) + AlgorithmIdentifier(15) + OCTET STRING header(4) for a 2048-bit RSA key.
    private const val PKCS8_HEADER_LENGTH = 26

    fun generate(): KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    fun pkcs8Pem(keyPair: KeyPair = generate()): String = pem("PRIVATE KEY", keyPair.private.encoded)

    fun pkcs1Pem(keyPair: KeyPair = generate()): String {
        val pkcs8 = keyPair.private.encoded
        return pem("RSA PRIVATE KEY", pkcs8.copyOfRange(PKCS8_HEADER_LENGTH, pkcs8.size))
    }

    private fun pem(
        label: String,
        der: ByteArray,
    ): String {
        val body = Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der)
        return "-----BEGIN $label-----\n$body\n-----END $label-----\n"
    }
}
