package com.decrux.pocketr.api.services

import com.decrux.pocketr.api.exceptions.BadRequestException
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort

/** The largest page size the UI offers. */
internal const val MAX_PAGE_SIZE = 100

/** Builds the request for one page (zero-based). A negative [page] or a [size] outside 1..100 is a bad request. */
fun pageRequest(
    page: Int,
    size: Int,
    sort: Sort,
): PageRequest {
    if (page < 0 || size !in 1..MAX_PAGE_SIZE) {
        throw BadRequestException("Page must not be negative and size must be between 1 and $MAX_PAGE_SIZE")
    }
    return PageRequest.of(page, size, sort)
}
