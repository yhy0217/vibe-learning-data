package com.faire.shipping.fulfillment.service.shipbob

import com.faire.proto.data.FaireMoney
import com.faire.shipping.fulfillment.jobs.ShipbobOrderShippedPayloadProduct
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService.ShippedFulfillmentProductIdentifier
import com.faire.shipping.fulfillment.service.FulfillmentShipmentEventsService.ShippedFulfillmentShipment
import com.faire.vendor.shipbob.models.ShipbobShipment

internal object ShipbobFulfillmentShipmentMapper {

    fun toProductIdentifiers(
        payloadProducts: List<ShipbobOrderShippedPayloadProduct>,
    ): List<ShippedFulfillmentProductIdentifier> {
        return ShipbobShippedProductMapper.toShippedFulfillmentProductIdentifiers(
            payloadProducts.map { product ->
                ShipbobShippedProductMapper.ShipbobShippedProduct(
                    referenceId = product.referenceId,
                    inventoryItemQuantities = product.inventoryItems.orEmpty().mapNotNull { it.quantity?.toLong() },
                )
            },
        )
    }

    fun toProductIdentifiers(shipment: ShipbobShipment): List<ShippedFulfillmentProductIdentifier> {
        return ShipbobShippedProductMapper.toShippedFulfillmentProductIdentifiers(
            shipment.products.map { product ->
                ShipbobShippedProductMapper.ShipbobShippedProduct(
                    referenceId = product.referenceId,
                    inventoryItemQuantities = product.inventoryItems.map { it.quantity },
                )
            },
        )
    }

    fun toFulfillmentShipment(
        shipment: ShipbobShipment,
        productIdentifiers: List<ShippedFulfillmentProductIdentifier>,
        fulfillmentPrice: FaireMoney,
    ): ShippedFulfillmentShipment {
        val tracking = checkNotNull(shipment.tracking) { "ShipBob shipment ${shipment.id} has no tracking" }
        return ShippedFulfillmentShipment(
            externalShipmentId = shipment.id.toString(),
            trackingNumber = checkNotNull(tracking.trackingNumber) {
                "ShipBob shipment ${shipment.id} has no tracking number"
            },
            carrier = checkNotNull(tracking.carrier) { "ShipBob shipment ${shipment.id} has no carrier" },
            fulfillmentPrice = fulfillmentPrice,
            shippedFulfillmentProductIdentifiers = productIdentifiers,
        )
    }
}
