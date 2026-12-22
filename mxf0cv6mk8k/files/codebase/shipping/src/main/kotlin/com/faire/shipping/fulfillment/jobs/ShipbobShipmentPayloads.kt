package com.faire.shipping.fulfillment.jobs

/**
 * Payload data classes for ShipBob shipment.* webhook topics
 * (shipment.delivered, shipment.canceled, shipment.exception, shipment.on_hold).
 */

/**
 * Represents an address in a ShipBob shipment webhook payload.
 */
internal data class ShipbobShipmentPayloadAddress(
    val address1: String?,
    val address2: String?,
    val city: String?,
    val companyName: String?,
    val country: String?,
    val state: String?,
    val zipCode: String?,
)

/**
 * Represents a recipient in a ShipBob shipment webhook payload.
 */
internal data class ShipbobShipmentPayloadRecipient(
    val address: ShipbobShipmentPayloadAddress?,
    val email: String?,
    val fullName: String?,
    val name: String?,
    val phoneNumber: String?,
)

/**
 * Represents a location in a ShipBob shipment webhook payload.
 */
internal data class ShipbobShipmentPayloadLocation(
    val id: Int?,
    val name: String?,
)

/**
 * Represents measurements in a ShipBob shipment webhook payload.
 */
internal data class ShipbobShipmentPayloadMeasurements(
    val depthIn: Double?,
    val lengthIn: Double?,
    val widthIn: Double?,
    val totalWeightOz: Double?,
)

/**
 * Represents an inventory item in a ShipBob shipment webhook payload.
 */
internal data class ShipbobShipmentPayloadInventoryItem(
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
 * Represents a product in a ShipBob shipment webhook payload.
 */
internal data class ShipbobShipmentPayloadProduct(
    val id: Int?,
    val name: String?,
    val referenceId: String?,
    val sku: String?,
    val inventoryItems: List<ShipbobShipmentPayloadInventoryItem>?,
)

internal data class ShipbobShipmentPayloadTracking(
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
 * Represents the main shipment payload from ShipBob webhook.
 * This is used for all shipment.* webhook topics.
 */
internal data class ShipbobShipmentPayload(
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
    val location: ShipbobShipmentPayloadLocation?,
    val measurements: ShipbobShipmentPayloadMeasurements?,
    val packageMaterialType: String?,
    val parentCartons: List<Any>?,
    val products: List<ShipbobShipmentPayloadProduct>?,
    val recipient: ShipbobShipmentPayloadRecipient?,
    val requireSignature: Boolean?,
    val shipOption: String?,
    val statusDetails: List<Any>?,
    val tracking: ShipbobShipmentPayloadTracking?,
)
