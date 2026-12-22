package com.faire.shipping.fulfillment.jobs

private const val CANCELLED_SHIPMENT_STATUS = "Cancelled"
private const val EXCEPTION_SHIPMENT_STATUS = "Exception"

/**
 * Payload data classes for ShipBob order.shipped webhook topic.
 */

/**
 * Represents an address in a ShipBob order.shipped webhook payload.
 */
internal data class ShipbobOrderShippedPayloadAddress(
    val address1: String?,
    val address2: String?,
    val city: String?,
    val companyName: String?,
    val country: String?,
    val state: String?,
    val zipCode: String?,
)

/**
 * Represents a recipient in a ShipBob order.shipped webhook payload.
 */
internal data class ShipbobOrderShippedPayloadRecipient(
    val address: ShipbobOrderShippedPayloadAddress?,
    val email: String?,
    val fullName: String?,
    val name: String?,
    val phoneNumber: String?,
)

/**
 * Represents a location in a ShipBob order.shipped webhook payload.
 */
internal data class ShipbobOrderShippedPayloadLocation(
    val id: Int?,
    val name: String?,
)

/**
 * Represents measurements in a ShipBob order.shipped webhook payload.
 */
internal data class ShipbobOrderShippedPayloadMeasurements(
    val depthIn: Double?,
    val lengthIn: Double?,
    val widthIn: Double?,
    val totalWeightOz: Double?,
)

/**
 * Represents an inventory item in a ShipBob order.shipped webhook payload.
 */
internal data class ShipbobOrderShippedPayloadInventoryItem(
    val id: Int?,
    val name: String?,
    val quantity: Int?,
    val quantityCommitted: Int?,
    val lot: String?,
    val expirationDate: String?,
    val isDangerousGoods: Boolean?,
    val serialNumbers: List<String>?,
)

/**
 * Represents a product in a shipment within a ShipBob order.shipped webhook payload.
 */
internal data class ShipbobOrderShippedPayloadProduct(
    val id: Int?,
    val name: String?,
    val referenceId: String?,
    val sku: String?,
    val inventoryItems: List<ShipbobOrderShippedPayloadInventoryItem>?,
)

/**
 * Represents a channel in a ShipBob order.shipped webhook payload.
 */
internal data class ShipbobOrderShippedPayloadChannel(
    val id: Int?,
    val name: String?,
)

/**
 * Represents financials in a ShipBob order.shipped webhook payload.
 */
internal data class ShipbobOrderShippedPayloadFinancials(
    val totalPrice: Double?,
)

/**
 * Represents an order-level product in a ShipBob order.shipped webhook payload.
 * This is different from ShipbobOrderShippedPayloadProduct used in shipments.
 */
internal data class ShipbobOrderShippedPayloadOrderProduct(
    val externalLineId: Int?,
    val gtin: String?,
    val id: Int?,
    val quantity: Int?,
    val quantityUnitOfMeasureCode: String?,
    val referenceId: String?,
    val sku: String?,
    val unitPrice: Double?,
    val upc: String?,
)

/**
 * Represents retailer program data in a ShipBob order.shipped webhook payload.
 */
internal data class ShipbobOrderShippedPayloadRetailerProgramData(
    val addresses: List<Any>?,
    val customerTicketNumber: String?,
    val deliveryDate: String?,
    val department: String?,
    val doNotShipBeforeDate: String?,
    val markForStore: String?,
    val purchaseOrderNumber: String?,
    val retailerProgramType: String?,
    val shipByDate: String?,
)

/**
 * Represents tracking information in a ShipBob order.shipped webhook payload.
 */
internal data class ShipbobOrderShippedPayloadTracking(
    val bol: String?,
    val carrier: String?,
    val carrierService: String?,
    val proNumber: String?,
    val scac: String?,
    val shippingDate: String?,
    val trackingNumber: String?,
    val trackingUrl: String?,
)

/**
 * Represents a shipment in a ShipBob order.shipped webhook payload.
 */
internal data class ShipbobOrderShippedPayloadShipment(
    val id: Int?,
    val orderId: Int?,
    val referenceId: String?,
    val status: String?,
    val createdDate: String?,
    val actualFulfillmentDate: String?,
    val deliveryDate: String?,
    val estimatedFulfillmentDate: String?,
    val estimatedFulfillmentDateStatus: String?,
    val lastTrackingUpdateAt: String?,
    val lastUpdateAt: String?,
    val giftMessage: String?,
    val insuranceValue: Double?,
    val invoiceAmount: Double?,
    val invoiceCurrencyCode: String?,
    val isTrackingUploaded: Boolean?,
    val location: ShipbobOrderShippedPayloadLocation?,
    val measurements: ShipbobOrderShippedPayloadMeasurements?,
    val packageMaterialType: String?,
    val parentCartons: List<Any>?,
    val products: List<ShipbobOrderShippedPayloadProduct>?,
    val recipient: ShipbobOrderShippedPayloadRecipient?,
    val requireSignature: Boolean?,
    val shipOption: String?,
    val statusDetails: List<Any>?,
    val tracking: ShipbobOrderShippedPayloadTracking?,
) {
    val isCancelled: Boolean
        get() = status.equals(CANCELLED_SHIPMENT_STATUS, ignoreCase = true)

    val isException: Boolean
        get() = status.equals(EXCEPTION_SHIPMENT_STATUS, ignoreCase = true)
}

/**
 * Represents shipping terms in a ShipBob order.shipped webhook payload.
 */
internal data class ShipbobOrderShippedPayloadShippingTerms(
    val carrierType: String?,
    val paymentTerm: String?,
)

/**
 * Represents a tag in a ShipBob order.shipped webhook payload.
 */
internal data class ShipbobOrderShippedPayloadTag(
    val name: String?,
    val value: String?,
)

/**
 * Represents the main order payload from ShipBob order.shipped webhook.
 */
internal data class ShipbobOrderShippedPayload(
    val channel: ShipbobOrderShippedPayloadChannel?,
    val createdDate: String?,
    val financials: ShipbobOrderShippedPayloadFinancials?,
    val giftMessage: String?,
    val id: Int?,
    val orderNumber: String?,
    val products: List<ShipbobOrderShippedPayloadOrderProduct>?,
    val purchaseDate: String?,
    val recipient: ShipbobOrderShippedPayloadRecipient?,
    val referenceId: String?,
    val retailerProgramData: ShipbobOrderShippedPayloadRetailerProgramData?,
    val shipments: List<ShipbobOrderShippedPayloadShipment>?,
    val shippingMethod: String?,
    val shippingTerms: ShipbobOrderShippedPayloadShippingTerms?,
    val status: String?,
    val tags: List<ShipbobOrderShippedPayloadTag>?,
    val type: String?,
)
