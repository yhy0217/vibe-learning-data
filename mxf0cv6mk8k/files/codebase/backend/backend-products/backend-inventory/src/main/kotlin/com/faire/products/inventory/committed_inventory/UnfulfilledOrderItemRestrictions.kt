// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory.committed_inventory

import com.faire.orders.DbOrderItem
import com.faire.orders.DbOrderItemProjectedQueryScope
import com.faire.orders.DbOrderItemTableDefType
import com.faire.orders.brand_orders.CommittedInventoryOrderItemCriteria
import com.faire.orders.brand_orders.DbBrandOrderTableDef

internal object UnfulfilledOrderItemRestrictions {
    /**
     * Restricts to order items whose quantity is still committed to inventory, and returns the
     * joined brand orders so callers can restrict on them further.
     */
    fun addUnfulfilledOrderItemRestrictions(
        scope: DbOrderItemProjectedQueryScope<*>,
        orderItems: DbOrderItemTableDefType,
    ): DbBrandOrderTableDef<DbOrderItem> = with(scope) {
        val brandOrders = join(orderItems.brandOrder)
        add(OpenBrandOrderCriteria.isOpen(brandOrders))
        CommittedInventoryOrderItemCriteria.addCommittedOrderItemRestrictions(this, orderItems)
        brandOrders
    }
}
