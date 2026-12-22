package com.faire.product_detail_page.producers

import com.faire.core.session.SessionData
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.ProductPageRetailerFetcher
import com.faire.product_detail_page.metrics.RetailerPrimaryRetryMetric.Endpoint
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerProducer @Inject constructor(
    private val transactor: Transactor,
    private val retailerFetcher: ProductPageRetailerFetcher,
) : Producer {
    @Produces
    fun produces(sessionData: SessionData): LayoutRetailer? {
        val retailerToken = sessionData.retailerToken ?: return null

        return transactor.callReplicaReadOnly { session ->
            retailerFetcher.findOrNull(session, retailerToken)
        } ?: retailerFetcher.retryOnPrimary(retailerToken, Endpoint.PRODUCT_DETAIL_PAGE)
    }
}
