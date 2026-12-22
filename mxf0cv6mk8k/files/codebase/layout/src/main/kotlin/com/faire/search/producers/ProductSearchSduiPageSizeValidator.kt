package com.faire.search.producers

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.proto.data.QueryProductsRequest
import com.faire.search.LayoutSDUISearchPageMetric

private val logger = Logger.getLogger(ProductArea.LAYOUT_SERVICE)

internal object ProductSearchSduiPageSizeValidator {
    fun validate(
        responseGridProductCount: Int,
        responsePageNumber: Long?,
        responsePageCount: Long?,
        queryProductsRequest: QueryProductsRequest,
        sessionData: SessionData?,
        requestInformation: RequestInformation?,
    ) {
        if (responseGridProductCount.toLong() == queryProductsRequest.pageSize) return

        val adjustedResponsePageNumber = if (queryProductsRequest.isOneBasedPageNumber == true) {
            responsePageNumber ?: 0
        } else {
            (responsePageNumber ?: 0) + 1
        }
        // Only empty results OR the last page should have less than pageSize results
        // If not, it indicates an error in search retrieval
        val normalizedResponsePageCount = responsePageCount ?: 0
        if (responsePageCount == 0L || adjustedResponsePageNumber >= normalizedResponsePageCount) return

        logger.error(
            "Layout SDUI search page: retrieval response does not match requested page size: " +
                "retailer: ${sessionData?.retailerToken?.id}, " +
                "query: ${queryProductsRequest.query}, " +
                "requestedPageSize: ${queryProductsRequest.pageSize}, " +
                "responsePageSize: $responseGridProductCount, " +
                "responsePageNumber: $responsePageNumber, " +
                "responsePageCount: $responsePageCount, ",
        )
        LayoutSDUISearchPageMetric.increment(
            formatErrorStage = LayoutSDUISearchPageMetric.FormatErrorStage.RETRIEVAL,
            requestInformation = requestInformation,
        )
    }
}
