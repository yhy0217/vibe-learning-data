package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.persistence.OrderItemQueries
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_SUGGESTED_ORDERS_CAP
import com.faire.pdp.producers.suggested_orders.ProductOrderHistory
import com.faire.pdp.producers.suggested_orders.ProductOrderHistoryResolver
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Loads the session retailer's previous orders of the product from Layout's own replicas.
 *
 * Kept in step with the monolith producer of the same name in `backend-product-details-page` until the
 * PDP extraction completes; both emit the shared [ProductOrderHistory] contract.
 */
@Singleton
internal class ProductOrderHistoryProducer @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        productToken: Token<PRODUCT>,
        sessionData: SessionData,
    ): ProductOrderHistory? {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return null
        if (!settings.get(retailerSessionData, QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727)) return null

        val orderItems = transactor.callReplicaReadOnly { session ->
            OrderItemQueries.findRecentBrandOrderItemsForRetailerAndProduct(
                session = session,
                retailerToken = retailerSessionData.retailerToken,
                productToken = productToken,
                maxBrandOrders = ProductOrderHistoryResolver.maxBrandOrdersToFetch(
                    settings.get(QUICK_ADD_PREVIOUS_QUANTITIES_SUGGESTED_ORDERS_CAP),
                ),
            )
        }
        if (orderItems.isEmpty()) return null

        // productOptionToken/quantity are guaranteed non-null by the query's addIsNotNull filters.
        return ProductOrderHistoryResolver.toProductOrderHistory(
            orderItems = orderItems,
            brandOrderToken = { it.brandOrderToken },
            brandOrderCreatedAt = { it.brandOrderCreatedAt },
            productOptionToken = { it.productOptionToken!! },
            quantity = { it.quantity!! },
            productCollectionToken = { it.productCollectionToken },
        )
    }
}
