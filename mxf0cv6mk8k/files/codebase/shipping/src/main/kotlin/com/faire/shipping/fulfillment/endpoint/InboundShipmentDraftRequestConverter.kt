package com.faire.shipping.fulfillment.endpoint

import com.faire.api.ApiException
import com.faire.api.requireRequestNotNull
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT_CONTAINER
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.InboundShipmentContainer
import com.faire.proto.shipping.InboundShipmentDraft
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentDraft
import org.joda.time.LocalDate

private val EXPECTED_ARRIVAL_DATE_FORMAT = Regex("\\d{4}-\\d{2}-\\d{2}")
private const val INVALID_EXPECTED_ARRIVAL_DATE_MESSAGE = "expectedArrivalDate must be a date in YYYY-MM-DD format"

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal object InboundShipmentDraftRequestConverter {
    fun toDraft(inboundShipmentDraft: InboundShipmentDraft?): FulfillmentInboundShipmentDraft {
        val draft = requireRequestNotNull(inboundShipmentDraft) { "inboundShipmentDraft is required" }
        return FulfillmentInboundShipmentDraft(
            purchaseOrderNumber = draft.purchaseOrderNumber,
            expectedArrivalDate = draft.expectedArrivalDate?.let { toExpectedArrivalDate(it) },
            packageType = requireRequestNotNull(
                draft.packageType?.takeUnless { it == PackageType.PACKAGE_TYPE_UNKNOWN },
            ) { "packageType is required" },
            packagingStrategy = requireRequestNotNull(
                draft.packagingStrategy?.takeUnless { it == PackagingStrategy.PACKAGING_STRATEGY_UNKNOWN },
            ) { "packagingStrategy is required" },
            dangerousGoodsConfirmed = draft.dangerousGoodsConfirmed == true,
            carrier = draft.carrier,
            containers = draft.containers.map { toContainer(it) },
        )
    }

    private fun toExpectedArrivalDate(expectedArrivalDate: String): LocalDate {
        if (!EXPECTED_ARRIVAL_DATE_FORMAT.matches(expectedArrivalDate)) {
            throw ApiException.badRequest(INVALID_EXPECTED_ARRIVAL_DATE_MESSAGE)
        }

        return try {
            LocalDate.parse(expectedArrivalDate)
        } catch (_: IllegalArgumentException) {
            throw ApiException.badRequest(INVALID_EXPECTED_ARRIVAL_DATE_MESSAGE)
        }
    }

    private fun toContainer(container: InboundShipmentContainer): FulfillmentInboundShipmentDraft.Container =
        FulfillmentInboundShipmentDraft.Container(
            inboundShipmentContainerToken = container.token?.toToken<FULFILLMENT_INBOUND_SHIPMENT_CONTAINER>(),
            trackingNumber = container.trackingNumber,
            items = container.items.map { item ->
                FulfillmentInboundShipmentDraft.Item(
                    productOptionToken = requireRequestNotNull(item.productOptionToken) { "productOptionToken is required" }
                        .toToken<PRODUCT_OPTION>(),
                    productToken = requireRequestNotNull(item.productToken) { "productToken is required" }
                        .toToken<PRODUCT>(),
                    expectedQuantity = requireRequestNotNull(item.expectedQuantity) { "expectedQuantity is required" }
                        .toInt(),
                )
            },
        )
}
