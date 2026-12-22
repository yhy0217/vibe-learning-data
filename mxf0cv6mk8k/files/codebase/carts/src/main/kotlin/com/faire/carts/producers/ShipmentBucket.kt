package com.faire.carts.producers

import com.faire.core.protos.ShippingWindow
import com.faire.orders.brand_orders.PreorderConsolidationResolver
import com.faire.proto.data.CartItem
import org.joda.time.LocalDate

/**
 * One shipment before it is rendered: the cart items that ship together, and the item whose ship
 * window the group is titled and dated by. Consolidation happens at this level so that merging two
 * shipments is just combining their items and keeping the later window, exactly as
 * [PreorderConsolidationResolver] describes it.
 */
internal data class ShipmentBucket(
    val groupName: String?,
    val isPreorder: Boolean,
    val isFaireSourceLeadTime: Boolean,
    val isFaireSourceCustomLeadTime: Boolean,
    val identifyingCartItem: CartItem,
    val items: List<CartItem>,
) {
    val shipDate: LocalDate?
        get() = ShippingWindow
            .from(identifyingCartItem.expectedShipDate, identifyingCartItem.expectedShipWindowDays)
            ?.end
            ?.toLocalDate()

    /**
     * Faire Source shipments are carved out for the same reason the in-stock group carves them out:
     * their lead time is Faire's, not the brand's, so the brand's in-stock ship date says nothing
     * about when they arrive.
     */
    val isConsolidatable: Boolean
        get() = isPreorder && !isFaireSourceLeadTime && !isFaireSourceCustomLeadTime

    fun withItemsMatching(predicate: (CartItem) -> Boolean): ShipmentBucket? {
        val matchingItems = items.filter(predicate).ifEmpty { return null }
        return copy(identifyingCartItem = matchingItems.first(), items = matchingItems)
    }

    /** [cluster] is ordered by ship date, as [PreorderConsolidationResolver.clusterByShipDate] returns it. */
    fun shipsWithinSpanOf(cluster: List<ShipmentBucket>): Boolean {
        val shipDate = shipDate ?: return false
        val earliest = cluster.first().shipDate ?: return false
        val latest = cluster.last().shipDate ?: return false
        return shipDate in earliest..latest
    }
}
