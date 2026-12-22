package com.faire.products.inventory.committed_inventory

import com.faire.orders.brand_orders.CommittedInventoryOrderItemCriteria
import com.faire.orders.brand_orders.DbBrandOrderTableDef
import com.faire.proto.data.BrandOrder
import com.faire.yawn.query.YawnQueryCriterion
import com.faire.yawn.query.YawnRestrictions

private val OPEN_BRAND_ORDER_STATES = setOf(
    BrandOrder.State.NEW,
    BrandOrder.State.BRAND_CONTACTED,
    BrandOrder.State.WAITING_ON_REVIEW,
    BrandOrder.State.PROCESSING,
    BrandOrder.State.BACKORDERED,
    BrandOrder.State.WAITING_ON_RELEASE,
    BrandOrder.State.PENDING_RETAILER_SHIPPING_COST_ADJUSTMENT_CONFIRMATION,
)

internal object OpenBrandOrderCriteria {
    fun <SOURCE : Any> isOpen(brandOrders: DbBrandOrderTableDef<SOURCE>): YawnQueryCriterion<SOURCE> {
        return YawnRestrictions.and(
            YawnRestrictions.`in`(brandOrders.state, OPEN_BRAND_ORDER_STATES),
            CommittedInventoryOrderItemCriteria.hasCommittedFulfillmentState(brandOrders),
        )
    }
}
