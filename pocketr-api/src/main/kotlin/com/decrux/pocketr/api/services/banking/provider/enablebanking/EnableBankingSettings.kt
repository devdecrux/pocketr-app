package com.decrux.pocketr.api.services.banking.provider.enablebanking

import com.decrux.pocketr.api.exceptions.BadRequestException
import com.decrux.pocketr.api.services.banking.provider.BankProviderException
import java.net.URI
import java.net.URISyntaxException

/** The per-user settings of the Enable Banking provider: validation, merging and leaving out the secrets. */
class EnableBankingSettings(
    private val jwtSigner: EnableBankingJwtSigner,
) {
    fun merge(
        stored: Map<String, String>?,
        update: Map<String, String?>,
    ): Map<String, String> {
        val applicationId = update[APPLICATION_ID]?.trim().orEmpty()
        val redirectUrl = update[REDIRECT_URL]?.trim().orEmpty()
        validateApplicationId(applicationId)
        validateRedirectUrl(redirectUrl)

        val providedKey = update[PRIVATE_KEY_PEM]?.takeIf { it.isNotBlank() }
        if (providedKey != null && providedKey.length > MAX_PRIVATE_KEY_LENGTH) {
            throw BadRequestException("Private key is too long")
        }
        val privateKeyPem = providedKey ?: stored?.get(PRIVATE_KEY_PEM) ?: throw BadRequestException("A private key is required")
        try {
            jwtSigner.validate(privateKeyPem)
        } catch (ex: BankProviderException) {
            throw BadRequestException(ex.message ?: "Invalid bank credentials")
        }
        return mapOf(APPLICATION_ID to applicationId, PRIVATE_KEY_PEM to privateKeyPem, REDIRECT_URL to redirectUrl)
    }

    fun settingsWithoutSecrets(settings: Map<String, String>): Map<String, String> =
        listOf(APPLICATION_ID, REDIRECT_URL).mapNotNull { key -> settings[key]?.let { key to it } }.toMap()

    private fun validateApplicationId(applicationId: String) {
        if (applicationId.isEmpty()) throw BadRequestException("Application id is required")
        if (applicationId.length > MAX_APPLICATION_ID_LENGTH) throw BadRequestException("Application id is too long")
    }

    private fun validateRedirectUrl(redirectUrl: String) {
        if (redirectUrl.isEmpty()) throw BadRequestException("Redirect URL is required")
        val uri =
            try {
                URI(redirectUrl)
            } catch (_: URISyntaxException) {
                throw BadRequestException("Redirect URL is not a valid URL")
            }
        if (uri.scheme != "https" || uri.host == null || uri.rawUserInfo != null || uri.rawFragment != null) {
            throw BadRequestException("Redirect URL must be an absolute https:// URL")
        }
        if (uri.path?.endsWith(CALLBACK_PATH_SUFFIX) != true) {
            throw BadRequestException("Redirect URL path must end with $CALLBACK_PATH_SUFFIX")
        }
    }

    companion object {
        const val APPLICATION_ID = "applicationId"
        const val PRIVATE_KEY_PEM = "privateKeyPem"
        const val REDIRECT_URL = "redirectUrl"
        private const val MAX_APPLICATION_ID_LENGTH = 255
        private const val MAX_PRIVATE_KEY_LENGTH = 16 * 1024
        private const val CALLBACK_PATH_SUFFIX = "/banking/callback"
    }
}
