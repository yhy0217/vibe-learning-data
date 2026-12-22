package com.faire.layout

import com.faire.proto.data.GetSDUIFilteredComponentsRequest
import com.faire.proto.data.HomepageLayoutRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Validate and normalize a homepage layout request
 */

@Singleton
class HomepageLayoutRequestNormalizer @Inject internal constructor() {
    fun normalize(
        request: GetSDUIFilteredComponentsRequest,
    ): HomepageLayoutRequest {
        validate(request)
        return HomepageLayoutRequest(
            pageNumber = request.paginationData!!.pageNumber,
            pageSize = request.paginationData!!.pageSize,
            returnRetrievalAndRankingDebugInfo = request.returnDebugInfo,
        )
    }

    private fun validate(
        request: GetSDUIFilteredComponentsRequest,
    ) {
        requireNotNull(request.paginationData) {
            "Pagination data must not be null"
        }
        requireNotNull(request.paginationData!!.pageSize) {
            "Page size must not be null"
        }
        require(request.paginationData!!.pageSize!! > 0L) {
            "Page size must be greater than 0"
        }
        require(request.paginationData!!.pageNumber == null || request.paginationData!!.pageNumber!! > 0L) {
            "Page number must be greater than 0"
        }
    }
}
