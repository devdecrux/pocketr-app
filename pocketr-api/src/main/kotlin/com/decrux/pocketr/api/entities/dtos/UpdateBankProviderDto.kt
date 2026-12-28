package com.decrux.pocketr.api.entities.dtos

/** Provider-specific settings; a blank or omitted secret keeps the stored one. */
data class UpdateBankProviderDto(
    val settings: Map<String, String?>,
) {
    // Settings can carry secrets (e.g. a private key): only the names are printed.
    override fun toString(): String = "UpdateBankProviderDto(settings=${settings.keys})"
}
