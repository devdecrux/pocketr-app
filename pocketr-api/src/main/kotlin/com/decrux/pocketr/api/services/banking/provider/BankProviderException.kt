package com.decrux.pocketr.api.services.banking.provider

enum class BankProviderErrorCode {
    SESSION_ENDED,
    WRONG_TRANSACTIONS_PERIOD,
    REDIRECT_URI_NOT_ALLOWED,
    OTHER,
}

class BankProviderException(
    val code: BankProviderErrorCode,
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)
