package com.faire.shop_integration.link.brand.sync.shopify.brandorder

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandOrder.CancelReason.CHANGE_REPLACE_ORDER
import com.faire.proto.data.BrandOrder.CancelReason.ITEM_OUT_OF_STOCK
import com.faire.proto.data.BrandOrder.CancelReason.REQUESTED_BY_RETAILER
import com.faire.proto.shopify.CancelShopifyOrderRequest
import com.faire.proto.shopify.FulfillmentOrder
import com.faire.proto.shopify.ShopifyOrder
import com.faire.proto.shopify.ShopifyOrder.CancelReason.customer
import com.faire.proto.shopify.ShopifyOrder.CancelReason.inventory
import com.faire.proto.shopify.ShopifyOrder.CancelReason.other
import com.faire.proto.shopify.ShopifyRefund
import com.faire.proto.shopify.ShopifyRefund.RefundLineItem.RestockType
import com.faire.shop_integration.OrderCancellationSyncPreference.FAIRE_TO_INTEGRATION
import com.faire.shop_integration.OrderCancellationSyncPreference.FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.logFailure
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries.FaireToShopifyCancelOrderData
import com.faire.shop_integration.syncpos.PosCredentials
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.shopify.client.ShopifyClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
private val FAIRE_TO_SHOPIFY_ORDER_CANCELLATION_SYNC_ENABLED_PREFERENCES = setOf(
    FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE,
    FAIRE_TO_INTEGRATION,
)

/**
 * Cancels brand orders on Shopify.
 */
@Singleton
internal class ShopifyBrandOrderCancelService @Inject internal constructor(
    private val brandLinkScoping: BrandLinkScoping,
    private val transactor: Transactor,
    private val shopifyClient: ShopifyClient,
    private val shopifyBrandOrderUtil: ShopifyBrandOrderUtil,
) {
    /**
     * Cancels orders on Shopify specified by their match ids.
     * If no ids are specified, we cancel all eligible orders (for the brand link)
     */
    fun cancelOrders(
        orderMatchIds: List<Id<DbFaireBrandOrderMatch>> = listOf(),
        isManualSync: Boolean = false,
    ): List<CancelOrderResult> {
        val cancellationSyncData = transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandLinkScoping.brandLinkId)
            val dbPosLink = dbBrandLink.pos_link

            if (!isManualSync && !dbBrandLink.push_orders) {
                return@callPrimaryReadOnly CancellationSyncData.Invalid("Order sync not enabled")
            }

            if (
                !isManualSync &&
                dbBrandLink.orderCancellationSyncPreference !in FAIRE_TO_SHOPIFY_ORDER_CANCELLATION_SYNC_ENABLED_PREFERENCES
            ) {
                return@callPrimaryReadOnly CancellationSyncData.Invalid(
                    message = "Faire to Shopify order cancellation sync not enabled",
                )
            }

            getCancellationSyncData(session, dbPosLink, orderMatchIds, isManualSync)
        }

        when (cancellationSyncData) {
            is CancellationSyncData.Invalid -> return listOf(CancelOrderResult.Skip(cancellationSyncData.message))
            is CancellationSyncData.Valid -> Unit // Data is eligible for sync, so continue executing this function
        }

        return cancellationSyncData.orders.map { cancelOrderData ->
            cancelSingleOrder(order = cancelOrderData)
        }
    }

    private fun cancelSingleOrder(order: FaireToShopifyCancelOrderData): CancelOrderResult {
        val fulfillmentOrders = shopifyClient.getShopifyFulfillmentOrders(
            posCredentials = checkNotNull(brandLinkScoping.posCredentials),
            orderId = order.posOrderExternalId,
        ).fulfillmentOrders

        // We only refund line items with fulfillment orders that have status open and with unsubmitted fulfillment
        // requests. We have run into errors when attempting to sync order cancellations in the past when we attempt to
        // refund line items with fulfillment orders and requests not in the states described before, and this avoids
        // needing to handle all possible combinations for the fulfillment order and request statuses.
        val fulfillmentOrdersWithRefundableLineItems = fulfillmentOrders.filter { fulfillmentOrder ->
            fulfillmentOrder.status == ShopifyFulfillmentOrderStatus.OPEN.value
                && fulfillmentOrder.requestStatus == ShopifyFulfillmentOrderRequestStatus.UNSUBMITTED.value
        }

        val refund = ShopifyRefund(
            refundLineItems = fulfillmentOrdersWithRefundableLineItems.flatMap { it.toRefundLineItems() },
        )

        val reason = order.cancelReason?.toShopifyCancelReason()
        try {
            shopifyClient.cancelOrder(
                posCredentials = checkNotNull(brandLinkScoping.posCredentials),
                orderId = order.posOrderExternalId.toLong(),
                cancelShopifyOrderRequest = CancelShopifyOrderRequest(
                    email = false,
                    reason = reason,
                    refund = refund,
                ),
            )
        } catch (e: ApiFailureException) {
            val errorMessage = "Failed to cancel order with id ${order.posOrderExternalId}"
            logger.logFailure(e) { errorMessage }

            if (e.failure.httpCode == 422) {
                transactor.callPrimary { session ->
                    val dbBrandOrderMatch = session.load(order.id)
                    dbBrandOrderMatch.syncStateManager.cancellationFailedOnShopify()
                    session.update(dbBrandOrderMatch)
                }
            }

            return CancelOrderResult.Error(errorMessage)
        }
        transactor.callPrimary { session ->
            val dbBrandOrderMatch = session.load(order.id)
            dbBrandOrderMatch.syncStateManager.cancellationPersistedOnIntegrationAndFaire()
            session.update(dbBrandOrderMatch)
        }

        return CancelOrderResult.Success
    }

    private fun getCancellationSyncData(
        session: ReadSession,
        dbPosLink: DbPosLink,
        orderMatchIds: List<Id<DbFaireBrandOrderMatch>>,
        isManualSync: Boolean,
    ): CancellationSyncData {
        val salesChannelLinkedAtThreshold = shopifyBrandOrderUtil.getSalesChannelLinkedAtThreshold(session, dbPosLink)
        val processingAtThreshold = shopifyBrandOrderUtil.getOrderLookBackThreshold()
        val cancelOrderData = FaireBrandOrderMatchQueries.findCancelOrderDataForFaireToShopifyCancellationSync(
            session = session,
            brandLinkId = brandLinkScoping.brandLinkId,
            orderMatchIds = orderMatchIds,
            salesChannelLinkedAtThreshold = salesChannelLinkedAtThreshold,
            processingAtThreshold = processingAtThreshold,
            isManualSync = isManualSync,
        )
        if (cancelOrderData.isEmpty()) {
            return CancellationSyncData.Invalid("Order match(es) with appropriate criteria not found")
        }

        return CancellationSyncData.Valid(
            posCredentials = dbPosLink.credentialsOrThrow(),
            orders = cancelOrderData,
        )
    }

    private sealed interface CancellationSyncData {
        class Invalid(val message: String) : CancellationSyncData
        class Valid(
            val posCredentials: PosCredentials,
            val orders: List<FaireToShopifyCancelOrderData>,
        ) : CancellationSyncData
    }

    /**
     * Represents the result of the attempted cancellation sync
     */
    sealed interface CancelOrderResult {
        /**
         * There was an error when cancelling the order on Shopify
         */
        class Error(val message: String) : CancelOrderResult

        /**
         * The cancel order request was skipped because required criteria was not met
         */
        class Skip(val message: String) : CancelOrderResult

        /**
         * The order(s) were successfully cancelled on Shopify
         */
        data object Success : CancelOrderResult
    }
}

private fun BrandOrder.CancelReason.toShopifyCancelReason(): ShopifyOrder.CancelReason {
    @Suppress("ElseCaseInsteadOfExhaustiveWhen")
    return when (this) {
        REQUESTED_BY_RETAILER, CHANGE_REPLACE_ORDER -> customer
        ITEM_OUT_OF_STOCK -> inventory
        else -> other
    }
}

private fun FulfillmentOrder.toRefundLineItems(): List<ShopifyRefund.RefundLineItem> {
    return lineItems.map { lineItem ->
        ShopifyRefund.RefundLineItem(
            lineItemId = lineItem.lineItemId,
            quantity = lineItem.fulfillableQuantity,
            locationId = assignedLocationId,
            restockType = RestockType.cancel,
        )
    }
}
