package com.faire.product_detail_page

import com.faire.api.ApiException
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireAdapter
import com.faire.layout.persistence.RetailerQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product_detail_page.metrics.RetailerPrimaryRetryMetric
import com.faire.product_detail_page.metrics.RetailerPrimaryRetryMetric.Endpoint
import com.faire.product_detail_page.metrics.RetailerPrimaryRetryMetric.Labels
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductPageRetailerFetcher @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) {
    fun findOrNull(session: ReadSession, token: Token<RETAILER>): LayoutRetailer? {
        return RetailerQueries.findByTokenOrNull(session, token)?.let { wireAdapter.toWire(it) }
    }

    fun retryOnPrimary(token: Token<RETAILER>, endpoint: Endpoint): LayoutRetailer {
        val retailer = transactor.callPrimaryReadOnly { session -> findOrNull(session, token) }
        RetailerPrimaryRetryMetric.increment(
            Labels.ENDPOINT withValue endpoint,
            Labels.RECOVERED withValue (retailer != null),
        )
        return retailer ?: throw ApiException.notFound(
            entityToken = token,
            message = "No Retailer found with token of $token",
        )
    }
}
