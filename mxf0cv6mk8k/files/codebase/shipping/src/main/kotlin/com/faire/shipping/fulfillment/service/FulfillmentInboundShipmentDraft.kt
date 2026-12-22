package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import org.joda.time.LocalDate

internal data class FulfillmentInboundShipmentDraft(
    val purchaseOrderNumber: String?,
    val expectedArrivalDate: LocalDate?,
    val packageType: PackageType,
    val packagingStrategy: PackagingStrategy,
    val dangerousGoodsConfirmed: Boolean,
    val carrier: String?,
    val containers: List<Container>,
) {
    data class Container(
        val inboundShipmentContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>?,
        val trackingNumber: String?,
        val items: List<Item>,
    )

    data class Item(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val productToken: Token<PRODUCT>,
        val expectedQuantity: Int,
    )
}
