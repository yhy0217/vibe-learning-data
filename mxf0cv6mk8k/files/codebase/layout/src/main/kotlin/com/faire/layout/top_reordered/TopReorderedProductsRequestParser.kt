package com.faire.layout.top_reordered

import com.faire.api.requireRequest

internal object TopReorderedProductsRequestParser {
    const val MAX_PAGE_SIZE = 100L

    fun parse(request: GetTopReorderedProductsRequest): TopReorderedProductsQuery {
        val urlIds = request.categoryUrlPath?.split("/").orEmpty()
        requireRequest(urlIds.size == 2 && urlIds.none { it.isBlank() }) {
            "categoryUrlPath must be \"{c1UrlId}/{c2UrlId}\""
        }

        val pageNumber = request.pagination?.pageNumber ?: 1L
        requireRequest(pageNumber >= 1) { "pagination.pageNumber must be at least 1" }

        val pageSize = request.pagination?.pageSize
        requireRequest(pageSize == null || pageSize in 1..MAX_PAGE_SIZE) {
            "pagination.pageSize must be between 1 and $MAX_PAGE_SIZE"
        }

        return TopReorderedProductsQuery(
            c1UrlId = urlIds[0],
            c2UrlId = urlIds[1],
            pageNumber = pageNumber,
            pageSize = pageSize,
        )
    }
}
