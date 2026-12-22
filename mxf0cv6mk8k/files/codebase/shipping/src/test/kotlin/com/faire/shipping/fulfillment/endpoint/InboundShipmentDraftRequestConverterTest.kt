package com.faire.shipping.fulfillment.endpoint

import com.faire.api.isBadRequest
import com.faire.common.Token
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.InboundShipmentContainer
import com.faire.proto.shipping.InboundShipmentDraft
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraft
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.LocalDate
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val PURCHASE_ORDER_NUMBER = "PO-1"
private const val CARRIER = "UPS"
private const val TRACKING_NUMBER = "1Z999AA10123456784"
private val CONTAINER_TOKEN = Token.generate<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>()
private val PRODUCT_OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()
private val PRODUCT_TOKEN = Token.generate<PRODUCT>()

private val DRAFT = InboundShipmentDraft(
    purchaseOrderNumber = PURCHASE_ORDER_NUMBER,
    expectedArrivalDate = "2026-11-30",
    packageType = PackageType.PALLET,
    packagingStrategy = PackagingStrategy.ONE_SKU_PER_CONTAINER,
    carrier = CARRIER,
    containers = listOf(
        InboundShipmentContainer(
            token = CONTAINER_TOKEN.id,
            trackingNumber = TRACKING_NUMBER,
            items = listOf(
                InboundShipmentContainer.Item(
                    productOptionToken = PRODUCT_OPTION_TOKEN.id,
                    productToken = PRODUCT_TOKEN.id,
                    expectedQuantity = 12,
                ),
            ),
        ),
    ),
)

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class InboundShipmentDraftRequestConverterTest {
    @Test
    fun `toDraft maps the request draft to the service draft`() {
        assertThat(InboundShipmentDraftRequestConverter.toDraft(DRAFT)).isEqualTo(
            FulfillmentInboundShipmentDraft(
                purchaseOrderNumber = PURCHASE_ORDER_NUMBER,
                expectedArrivalDate = LocalDate(2026, 11, 30),
                packageType = PackageType.PALLET,
                packagingStrategy = PackagingStrategy.ONE_SKU_PER_CONTAINER,
                dangerousGoodsConfirmed = false,
                carrier = CARRIER,
                containers = listOf(
                    FulfillmentInboundShipmentDraft.Container(
                        inboundShipmentContainerToken = CONTAINER_TOKEN,
                        trackingNumber = TRACKING_NUMBER,
                        items = listOf(
                            FulfillmentInboundShipmentDraft.Item(
                                productOptionToken = PRODUCT_OPTION_TOKEN,
                                productToken = PRODUCT_TOKEN,
                                expectedQuantity = 12,
                            ),
                        ),
                    ),
                ),
            ),
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["30/11/2026", "2026-11", "2026-02-30"])
    fun `toDraft rejects an expected arrival date that is not a real YYYY-MM-DD date`(expectedArrivalDate: String) {
        assertThatThrownBy {
            InboundShipmentDraftRequestConverter.toDraft(DRAFT.copy(expectedArrivalDate = expectedArrivalDate))
        }.isBadRequest("expectedArrivalDate must be a date in YYYY-MM-DD format")
    }
}
