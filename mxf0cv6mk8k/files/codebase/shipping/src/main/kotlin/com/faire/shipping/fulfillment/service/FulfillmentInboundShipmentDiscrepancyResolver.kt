package com.faire.shipping.fulfillment.service

/** Its own type, not a vendor DTO: REST calls this `inventory_quantities[]`, webhooks `inventory_items[]`. */
internal data class FulfillmentInboundShipmentItemQuantities(
    val expectedQuantity: Int,
    val stowedQuantity: Int,
)

/** Provisional. Only meaningful once terminal, so callers invoke it from inside their own completed branch. */
internal object FulfillmentInboundShipmentDiscrepancyResolver {
    /**
     * True when any SKU's stowed units differ from its expected units. Received units are ignored, so 10 expected,
     * 12 received and 10 stowed has no discrepancy.
     */
    fun hasDiscrepancies(items: List<FulfillmentInboundShipmentItemQuantities>): Boolean = items.any(::isDiscrepant)

    fun countMismatchedSkus(items: List<FulfillmentInboundShipmentItemQuantities>): Int = items.count(::isDiscrepant)

    private fun isDiscrepant(item: FulfillmentInboundShipmentItemQuantities): Boolean =
        item.stowedQuantity != item.expectedQuantity
}
