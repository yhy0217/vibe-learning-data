package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_ORDER
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.FULFILLMENT_REQUEST
import com.faire.common.TokenType.FULFILLMENT_SHIPMENT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.data.FaireMoney
import com.faire.shipping.proto.FulfillmentItem.FulfillmentRequestItemType
import com.faire.shipping.proto.FulfillmentVendor
import org.joda.time.DateTime

internal interface FulfillmentShipmentEventsService {
    /**
     * Creates a fulfillment shipment, links request items based on the shipped products,
     * and registers tracking for automatic status updates.
     */
    fun createFulfillmentShipmentAndLinkRelatedEntities(
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        fulfillmentVendor: FulfillmentVendor,
        shipment: ShippedFulfillmentShipment,
    ): Token<FULFILLMENT_SHIPMENT>

    fun createBackendShipments(
        fulfillmentOrderToken: Token<FULFILLMENT_ORDER>,
        fulfillmentRequestToken: Token<FULFILLMENT_REQUEST>,
        fulfillmentVendor: FulfillmentVendor,
        fulfillmentShipments: List<ShippedFulfillmentShipment>,
    )

    fun setOnHoldByToken(fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>)

    fun cancelByToken(fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>)

    fun advanceToDelivered(fulfillmentShipmentToken: Token<FULFILLMENT_SHIPMENT>, deliveredAt: DateTime)

    fun findShipmentTokenByVendorAndExternalShipmentId(
        fulfillmentVendor: FulfillmentVendor,
        externalShipmentId: String,
    ): Token<FULFILLMENT_SHIPMENT>?

    data class ShippedFulfillmentShipment(
        val externalShipmentId: String,
        val trackingNumber: String,
        val carrier: String,
        val fulfillmentPrice: FaireMoney,
        val shippedFulfillmentProductIdentifiers: List<ShippedFulfillmentProductIdentifier>,
    )

    data class ShippedFulfillmentProductIdentifier(
        val productOptionToken: Token<PRODUCT_OPTION>? = null,
        val quantity: Long,
        val itemType: FulfillmentRequestItemType = FulfillmentRequestItemType.REGULAR,
        val prepackVendorMatchToken: Token<FULFILLMENT_PRODUCT_VENDOR_MATCHES>? = null,
    ) {
        init {
            require((productOptionToken == null) != (prepackVendorMatchToken == null)) {
                "Exactly one of productOptionToken or prepackVendorMatchToken must be set"
            }
        }
    }
}
