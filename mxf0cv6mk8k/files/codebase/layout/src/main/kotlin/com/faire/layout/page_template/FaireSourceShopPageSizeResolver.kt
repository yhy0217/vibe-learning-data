package com.faire.layout.page_template

import com.faire.api.ApiException.Companion.badRequest

internal object FaireSourceShopPageSizeResolver {
    const val CONTROL_PAGE_SIZE = 36
    const val EXPANDED_PAGE_SIZE = 45
    private const val MAX_SEARCH_RESULTS = 10_000L

    fun shouldUseExpandedTemplate(
        requestedPageSize: Int?,
    ): Boolean = requestedPageSize == EXPANDED_PAGE_SIZE

    fun resolve(
        requestedPageNumber: Long?,
        requestedPageSize: Long?,
        defaultPageSize: Long,
    ): Pagination {
        val pageNumber = requestedPageNumber ?: 1L
        if (pageNumber <= 0L) {
            throw badRequest("Page number must be greater than 0")
        }
        if (pageNumber > Int.MAX_VALUE.toLong()) {
            throw badRequest("Page number is too large")
        }

        val useExpandedTemplate = shouldUseExpandedTemplate(
            requestedPageSize = requestedPageSize?.toInt(),
        )
        val fallbackPageSize = if (useExpandedTemplate) {
            EXPANDED_PAGE_SIZE.toLong()
        } else {
            defaultPageSize
        }
        val effectivePageSize = requestedPageSize ?: fallbackPageSize
        if (effectivePageSize <= 0L) {
            throw badRequest("Page size must be larger than 0")
        }
        if (effectivePageSize > Int.MAX_VALUE.toLong()) {
            throw badRequest("Page size is too large")
        }

        val maxPageSize = if (useExpandedTemplate) {
            EXPANDED_PAGE_SIZE.toLong()
        } else {
            CONTROL_PAGE_SIZE.toLong()
        }
        val pageSize = minOf(effectivePageSize, maxPageSize)
        if (pageNumber > MAX_SEARCH_RESULTS / pageSize) {
            throw badRequest("Requesting beyond the pagination limit")
        }

        return Pagination(
            pageNumber = pageNumber,
            pageSize = pageSize,
            useExpandedTemplate = useExpandedTemplate,
        )
    }

    data class Pagination(
        val pageNumber: Long,
        val pageSize: Long,
        val useExpandedTemplate: Boolean,
    )
}
