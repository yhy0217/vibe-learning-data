package com.faire.product_based_collections

import com.faire.core.Page
import com.faire.proto.data.PaginationData

internal object RetailerProductBasedCollectionPaginator {
    const val DEFAULT_PAGE_SIZE = 20
    const val MAX_PAGE_SIZE = 100

    fun paginationRequestOrNull(
        paginationEnabled: Boolean,
        pageNumber: Int?,
        pageSize: Int?,
        defaultPageSize: Int = DEFAULT_PAGE_SIZE,
    ): RetailerCollectionPaginationRequest? {
        if (!paginationEnabled || (pageNumber == null && pageSize == null)) {
            return null
        }

        return RetailerCollectionPaginationRequest(
            pageNumber = pageNumber?.takeIf { it > 0 } ?: 1,
            pageSize = pageSize?.takeIf { it > 0 }?.coerceAtMost(MAX_PAGE_SIZE) ?: defaultPageSize,
        )
    }

    fun toPaginationData(
        request: RetailerCollectionPaginationRequest,
        totalResults: Long,
    ): PaginationData {
        return Page.buildPaginationData(
            pageNumber = request.pageNumber.toLong(),
            pageSize = request.pageSize.toLong(),
            totalResults = totalResults,
        )
    }
}

internal data class RetailerCollectionPaginationRequest(
    val pageNumber: Int,
    val pageSize: Int,
) {
    fun offsetFitsInInt(): Boolean =
        (pageNumber.toLong() - 1) * pageSize.toLong() <= Int.MAX_VALUE
}
