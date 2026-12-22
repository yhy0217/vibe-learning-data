package com.faire.shop_integration.faire.order

import com.faire.core.event.SingleEventConsumer
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.events.OrderEvent
import com.faire.orders.events.OrderEventType
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Event consumer for [OrderEvent]s, only used for brand integrations at this moment.
 * Check [FaireBrandOrderEventConsumer] and [FaireOrderItemEventConsumer] for retailer implementation.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class FaireOrderEventConsumer @Inject internal constructor(
    private val transactor: Transactor,
    private val orderEventListeners: List<FaireOrderEventListener>,
) : SingleEventConsumer<OrderEvent> {

    override fun consume(event: OrderEvent) {
        handle(event = event)
    }

    fun handle(event: OrderEvent): JobRun {
        // All listeners will be called and executed in the same transaction. This way if one of
        // them fails, nothing is committed to the DB etc.
        transactor.callPrimary { session -> handle(session, event) }
        return JobRun.done()
    }

    private fun handle(
        session: WriteSession,
        event: OrderEvent,
    ) {
        val brandOrderEvent by lazy { event.brandOrder!! }
        val brandOrderToken by lazy { event.brandOrderToken!! }
        val orderItemToken by lazy { event.orderItemToken!! }

        for (listener in orderEventListeners) {
            for (orderEvent in event.events) {
                when (orderEvent) {
                    OrderEventType.ORDER_SUBMITTED -> listener.onOrderSubmitted(session, event)
                    OrderEventType.ORDER_FAILED -> listener.onOrderFailed(session, event)
                    OrderEventType.ORDER_CANCELED -> listener.onOrderCanceled(session, event)
                    OrderEventType.ORDER_ITEM_CANCELED -> listener.onOrderItemCanceled(session, orderItemToken)
                    OrderEventType.SHIPMENT_IN_TRANSIT -> listener.onShipmentInTransit(session, event)
                    OrderEventType.SHIPMENT_DELIVERED -> listener.onShipmentDelivered(session, event)
                    OrderEventType.BRAND_ORDER_SPLIT -> listener.onBrandOrderSplit(session, brandOrderEvent)
                    OrderEventType.BRAND_ORDER_SUBMITTED -> listener.onBrandOrderSubmitted(session, brandOrderEvent)
                    OrderEventType.BRAND_ORDER_BRAND_CONTACTED -> listener.onBrandOrderBrandContacted(session, brandOrderEvent)
                    OrderEventType.BRAND_ORDER_BACKORDERED -> listener.onBrandOrderBackordered(session, brandOrderEvent)
                    OrderEventType.BRAND_ORDER_PROCESSING -> listener.onBrandOrderProcessing(session, brandOrderEvent)
                    OrderEventType.ORDER_SHIPPED_WAITING_ON_CARRIER_DATA ->
                        listener.onBrandOrderShippedWaitingOnCarrierData(session, brandOrderEvent)
                    OrderEventType.BRAND_ORDER_SHIPPED -> listener.onBrandOrderShipped(session, brandOrderEvent)
                    OrderEventType.SHIPPING_COST_UPDATED -> listener.onShippingCostUpdated(session, brandOrderToken)
                    OrderEventType.BRAND_ORDER_DELIVERED -> listener.onBrandOrderDelivered(session, brandOrderEvent)
                    OrderEventType.BRAND_ORDER_ISSUE_REPORT_APPROVED ->
                        listener.onBrandOrderIssueReportApproved(session, brandOrderEvent)
                    OrderEventType.BRAND_ORDER_CANCELED -> listener.onBrandOrderCanceled(session, brandOrderEvent)
                    OrderEventType.BRAND_ORDER_EDITED -> listener.onBrandOrderEdited(session, brandOrderEvent)
                    OrderEventType.RETURN_ORDER_SHIPPED -> listener.onReturnOrderShipped(session, event)
                    OrderEventType.RETURN_ORDER_DELIVERED -> listener.onReturnOrderDelivered(session, event)
                    OrderEventType.MAKER_BUYBACK_RETURN_SHIPPED -> listener.onMakerBuybackReturnShipped(session, event)
                    OrderEventType.MAKER_BUYBACK_RETURN_DELIVERED -> listener.onMakerBuybackReturnDelivered(session, event)
                    OrderEventType.BRAND_ORDER_ISSUE_RETURN_SHIPPED -> listener.onBrandOrderIssueReturnShipped(session, event)
                    OrderEventType.RETURN_REQUESTED -> listener.onReturnRequested(session, event)
                    OrderEventType.BRAND_ORDER_BACKORDERED_PENDING_RETAILER ->
                        listener.onBrandOrderBackorderedPendingRetailer(session, brandOrderEvent)
                    OrderEventType.DTF_RECONCILIATION_FINALIZED ->
                        listener.onDtfReconciliationFinalized(session, brandOrderToken)
                }
            }
        }
    }
}
