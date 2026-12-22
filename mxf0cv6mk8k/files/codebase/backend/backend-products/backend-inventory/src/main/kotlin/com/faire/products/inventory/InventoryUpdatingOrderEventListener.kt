// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.orders.DbOrder
import com.faire.orders.DbOrderItem
import com.faire.orders.brand_orders.BrandOrderInventoryRestorationTracker
import com.faire.orders.brand_orders.DbBrandOrder
import com.faire.orders.events.OrderEvent
import com.faire.orders.events.OrderEventListener
import com.faire.persistence.WriteSession
import com.faire.persistence.accessReplicatedAsNotNull
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.OrderingProductInventorySetting.USE_BRAND_ORDER_EVENT_COMMITTED_INVENTORY_FIELD_261022
import com.faire.proto.data.OrderItemCancelReason
import com.faire.proto.data.Product
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class InventoryUpdatingOrderEventListener @Inject constructor(
    private val productInventoryAdjuster: ProductInventoryAdjuster,
    private val orderInventoryWriteLocationResolver: OrderInventoryWriteLocationResolver,
    private val brandOrderInventoryRestorationTracker: BrandOrderInventoryRestorationTracker,
    private val settings: Settings,
) : OrderEventListener {
    override fun onOrderSubmitted(session: WriteSession, dbOrder: DbOrder, context: OrderEvent.OrderSubmittedContext?) {
        for (dbBrandOrder in dbOrder.brandOrders) {
            if (dbBrandOrder.brand.isInternal) {
                // Internal Faire brands like maker market don't use inventory tracking.
                continue
            }

            val inventoryLocationToken = orderInventoryWriteLocationResolver.resolve(
                session = session,
                brandToken = dbBrandOrder.brandToken,
                orderInventoryLocationToken = dbBrandOrder.inventoryLocationToken,
            )

            // group by product for efficiency
            val dbOrderItemsByProduct = dbBrandOrder.items.groupBy { it.productOption.product.accessReplicatedAsNotNull() }

            for ((dbProduct, orderItems) in dbOrderItemsByProduct) {
                val adjustmentsByProductOptionToken = orderItems
                    .asSequence()
                    .filter { !it.isTester() }
                    .groupBy { it.productOptionToken }
                    .mapValues { (_, orderItems) ->
                        InventoryAdjustment.Adjustment(orderItems.sumOf { it.quantity })
                    }

                productInventoryAdjuster.adjustCommittedUnitsAsync(
                    brandToken = dbProduct.brandToken,
                    productToken = dbProduct.token,
                    adjustments = adjustmentsByProductOptionToken,
                    changeSource = PRODUCT_INVENTORY_CHANGE_SOURCE,
                    inventoryLocationToken = inventoryLocationToken,
                )
            }
        }
    }

    override fun onOrderItemCanceled(
        session: WriteSession,
        dbOrderItem: DbOrderItem,
        doNotRestockItem: Boolean,
        committedInventoryPreviouslyReleased: Boolean,
    ) {
        if (dbOrderItem.brand.isInternal) {
            // Internal Faire brands like maker market don't use inventory tracking.
            return
        }
        if (dbOrderItem.cancelReason == OrderItemCancelReason.BACKORDERED) {
            // Backorder means our recorded stock level was wrong - don't put the items back since that'll just make the
            // non-existent items available for sale again.
            return
        }
        if (dbOrderItem.discontinued == true) {
            // Discontinued means that the item won't be available again so we shouldn't put the items back since they won't
            // be available for purchase again.
            return
        }
        if (dbOrderItem.isTester()) {
            // Testers don't affect inventory levels
            return
        }

        val dbBrandOrder = dbOrderItem.brandOrder ?: dbOrderItem.delinkedBrandOrder
        val productToken = dbOrderItem.productToken
        val brandToken = dbOrderItem.brandToken

        onOrderItemCanceledForCommittedInventory(
            session = session,
            dbOrderItem = dbOrderItem,
            brandToken = brandToken,
            productToken = productToken,
            dbBrandOrder = dbBrandOrder,
            doNotRestockItem = doNotRestockItem,
            committedInventoryPreviouslyReleased = committedInventoryPreviouslyReleased &&
                settings.get(brandToken, USE_BRAND_ORDER_EVENT_COMMITTED_INVENTORY_FIELD_261022),
        )
    }

    private fun onOrderItemCanceledForCommittedInventory(
        session: WriteSession,
        dbOrderItem: DbOrderItem,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        dbBrandOrder: DbBrandOrder?,
        doNotRestockItem: Boolean,
        committedInventoryPreviouslyReleased: Boolean,
    ) {
        val wasRestorativeJobPublished = dbBrandOrder != null &&
            brandOrderInventoryRestorationTracker.wasRestorativeJobPublished(dbBrandOrder.token)

        val adjustment = CanceledOrderItemCommittedInventoryAdjustmentResolver.resolve(
            brandOrderState = dbBrandOrder?.state,
            brandOrderCancelReason = dbBrandOrder?.cancelReason,
            committedInventoryPreviouslyReleased = committedInventoryPreviouslyReleased,
            wasRestorativeJobPublished = wasRestorativeJobPublished,
            brandOrderFulfillmentState = dbBrandOrder?.fulfillmentState,
            doNotRestockItem = doNotRestockItem,
            canceledQuantity = dbOrderItem.quantity,
        )
        val inventoryLocationToken = orderInventoryWriteLocationResolver.resolve(
            session = session,
            brandToken = brandToken,
            orderInventoryLocationToken = dbBrandOrder?.inventoryLocationToken,
        )

        when (adjustment) {
            is CanceledOrderItemCommittedInventoryAdjustmentResolver.Adjustment.None -> Unit

            is CanceledOrderItemCommittedInventoryAdjustmentResolver.Adjustment.RestoreOnHand ->
                productInventoryAdjuster.adjustOnHandUnitsAsync(
                    brandToken = brandToken,
                    productToken = productToken,
                    adjustments = mapOf(
                        dbOrderItem.productOptionToken to InventoryAdjustment.Adjustment(adjustment.quantityDelta),
                    ),
                    changeSource = PRODUCT_INVENTORY_CHANGE_SOURCE,
                    inventoryLocationToken = inventoryLocationToken,
                )

            is CanceledOrderItemCommittedInventoryAdjustmentResolver.Adjustment.DeductOnHandAndCommittedEqually ->
                productInventoryAdjuster.adjustOnHandAndCommittedUnitsEquallyAsync(
                    brandToken = brandToken,
                    productToken = productToken,
                    adjustments = mapOf(
                        dbOrderItem.productOptionToken to InventoryAdjustment.Adjustment(adjustment.quantityDelta),
                    ),
                    changeSource = PRODUCT_INVENTORY_CHANGE_SOURCE,
                    inventoryLocationToken = inventoryLocationToken,
                )

            is CanceledOrderItemCommittedInventoryAdjustmentResolver.Adjustment.DeductCommittedOnly ->
                productInventoryAdjuster.adjustCommittedUnitsAsync(
                    brandToken = brandToken,
                    productToken = productToken,
                    adjustments = mapOf(
                        dbOrderItem.productOptionToken to InventoryAdjustment.Adjustment(adjustment.quantityDelta),
                    ),
                    changeSource = PRODUCT_INVENTORY_CHANGE_SOURCE,
                    inventoryLocationToken = inventoryLocationToken,
                )
        }
    }
}

/**
 * In this event listener we don't have information about who made the change, so we set all the "created by" fields to null.
 */
private val PRODUCT_INVENTORY_CHANGE_SOURCE = ProductCreationSource(
    createdWith = Product.CreatedWith.ORDER_MANAGEMENT,
    createdBy = null,
    createdByUserToken = null,
    createdWithApiPartnerToken = null,
)
