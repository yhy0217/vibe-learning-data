package com.faire.layout.data_providers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandOrderTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandOrder
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.RETAILER_LAYOUT_ELEMENTS)

private val PAST_BRAND_CONTACTED_STATES: Set<BrandOrder.State> = setOf(
    BrandOrder.State.BRAND_CONTACTED,
    BrandOrder.State.PROCESSING,
    BrandOrder.State.BACKORDERED,
    BrandOrder.State.SHIPPED,
    BrandOrder.State.DELIVERED,
)

/**
 * Fetches the number of times a retailer has ordered from specific brands.
 */
@Singleton
internal class RetailerBrandOrderCountFetcher @Inject constructor(
    private val transactor: Transactor,
) {
    /**
     * Returns a map of brand tokens to the number of times the retailer has ordered from that brand.
     */
    @Trace
    fun getOrderCounts(
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, Long> {
        if (brandTokens.isEmpty()) {
            return mapOf()
        }

        return try {
            transactor.callReplicaReadOnly { session ->
                val orders = session.createYawnCriteria(DbBrandOrderTable) { orders ->
                    addEq(orders.retailerToken, retailerToken)
                    addIn(orders.brandToken, brandTokens)
                    addIn(orders.state, PAST_BRAND_CONTACTED_STATES)
                }.list()

                orders.groupBy { it.brandToken }
                    .mapValues { (_, ordersForBrand) -> ordersForBrand.size.toLong() }
            }
        } catch (e: Exception) {
            logger.error(
                e,
                "Failed to fetch retailer brand order counts",
                mapOf(
                    "retailerToken" to retailerToken.id,
                    "brandCount" to brandTokens.size,
                ),
            )
            mapOf()
        }
    }
}
