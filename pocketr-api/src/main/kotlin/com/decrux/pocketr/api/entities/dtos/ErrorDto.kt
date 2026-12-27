package com.decrux.pocketr.api.entities.dtos

/** Body of an error response. [message] is written for the user; the UI shows it as is. */
data class ErrorDto(
    val status: Int,
    val error: String?,
    val message: String?,
)
