package com.faire.shop_integration.faire.brand

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BrandOrder
import com.faire.retailers.internal_service.InternalBrandOrder
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_SETUP)

private val PRE_PROCESSING_STATES: Set<BrandOrder.State> = setOf(
    BrandOrder.State.NEW,
    BrandOrder.State.BRAND_CONTACTED,
    BrandOrder.State.CANCELED,
    BrandOrder.State.BACKORDERED,
    BrandOrder.State.PENDING_RETAILER_CONFIRMATION,
)

@Singleton
internal class FaireBrandOrderValidator @Inject constructor(
    private val gson: Gson,
) {
    fun isValid(order: InternalBrandOrder): Boolean {
        if (order.createdAt == null || order.updatedAt == null) {
            logger.warn { "Order with null timestamp (or no brand_contacted_at): " + gson.toJson(order) }
            return false
        }

        if (order.processingAt == null && order.state !in PRE_PROCESSING_STATES) {
            logger.warn { "Order in state ${order.state} must have a processingAt timestamp: " + gson.toJson(order) }
            return false
        }

        return true
    }
}
