package com.decrux.pocketr.api.controllers

import com.decrux.pocketr.api.services.banking.provider.PsuHeaders
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpHeaders

internal fun HttpServletRequest.toPsuHeaders() =
    PsuHeaders(
        ipAddress = remoteAddr,
        userAgent = getHeader(HttpHeaders.USER_AGENT),
        accept = getHeader(HttpHeaders.ACCEPT),
        acceptLanguage = getHeader(HttpHeaders.ACCEPT_LANGUAGE),
        acceptEncoding = getHeader(HttpHeaders.ACCEPT_ENCODING),
    )
