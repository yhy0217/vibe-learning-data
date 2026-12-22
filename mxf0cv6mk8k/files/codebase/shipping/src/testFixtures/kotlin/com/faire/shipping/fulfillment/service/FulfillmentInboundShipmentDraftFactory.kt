package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import org.joda.time.LocalDate

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal object FulfillmentInboundShipmentDraftFactory {
    const val PURCHASE_ORDER_NUMBER = "PO-1"
    const val TRACKING_NUMBER = "1Z999AA10123456784"
    const val CARRIER = "UPS"
    const val EXPECTED_QUANTITY = 4

    val EXPECTED_ARRIVAL_DATE = LocalDate(2026, 12, 1)
    val PRODUCT_OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()
    val OTHER_PRODUCT_OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()
    val PRODUCT_TOKEN = Token.generate<PRODUCT>()

    fun draft(
        packageType: PackageType = PackageType.BOX,
        packagingStrategy: PackagingStrategy = PackagingStrategy.MULTIPLE_SKUS_PER_CONTAINER,
        purchaseOrderNumber: String? = PURCHASE_ORDER_NUMBER,
        expectedArrivalDate: LocalDate? = EXPECTED_ARRIVAL_DATE,
        dangerousGoodsConfirmed: Boolean = false,
        carrier: String? = CARRIER,
        containers: List<FulfillmentInboundShipmentDraft.Container> = listOf(container()),
    ): FulfillmentInboundShipmentDraft = FulfillmentInboundShipmentDraft(
        purchaseOrderNumber = purchaseOrderNumber,
        expectedArrivalDate = expectedArrivalDate,
        packageType = packageType,
        packagingStrategy = packagingStrategy,
        dangerousGoodsConfirmed = dangerousGoodsConfirmed,
        carrier = carrier,
        containers = containers,
    )

    fun container(
        inboundShipmentContainerToken: Token<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>? = null,
        trackingNumber: String? = TRACKING_NUMBER,
        items: List<FulfillmentInboundShipmentDraft.Item> = listOf(item()),
    ): FulfillmentInboundShipmentDraft.Container = FulfillmentInboundShipmentDraft.Container(
        inboundShipmentContainerToken = inboundShipmentContainerToken,
        trackingNumber = trackingNumber,
        items = items,
    )

    fun item(
        productOptionToken: Token<PRODUCT_OPTION> = PRODUCT_OPTION_TOKEN,
        productToken: Token<PRODUCT> = PRODUCT_TOKEN,
    ): FulfillmentInboundShipmentDraft.Item = FulfillmentInboundShipmentDraft.Item(
        productOptionToken = productOptionToken,
        productToken = productToken,
        expectedQuantity = EXPECTED_QUANTITY,
    )
}
