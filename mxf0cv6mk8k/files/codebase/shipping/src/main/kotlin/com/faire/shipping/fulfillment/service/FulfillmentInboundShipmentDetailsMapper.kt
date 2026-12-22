package com.faire.shipping.fulfillment.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.shipping.InboundShipmentContainer
import com.faire.proto.shipping.InboundShipmentDetails
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentContainer
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentItem

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal object FulfillmentInboundShipmentDetailsMapper {
    fun toDetails(
        session: ReadSession,
        dbInboundShipment: DbFulfillmentInboundShipment,
        dbContainers: List<DbFulfillmentInboundShipmentContainer>,
        dbItems: List<DbFulfillmentInboundShipmentItem>,
    ): InboundShipmentDetails {
        val quantityTotals = FulfillmentInboundShipmentQuantityTotals(
            expected = dbItems.sumOf { it.expectedQuantity.toLong() },
            stowed = dbItems.asSequence()
                .mapNotNull { it.stowedQuantity?.toLong() }
                .reduceOrNull { total, stowedQuantity -> total + stowedQuantity },
        )
        val skuQuantities = dbItems.groupBy { it.vendorInventoryId }.values.map { skuItems ->
            FulfillmentInboundShipmentItemQuantities(
                expectedQuantity = skuItems.sumOf { it.expectedQuantity },
                stowedQuantity = skuItems.sumOf { it.stowedQuantity ?: 0 },
            )
        }
        val sortedDbContainers = dbContainers.sortedWith(compareBy({ it.containerNumber }, { it.token.id }))
        val dbItemsByContainerToken = dbItems.asSequence()
            .sortedWith(compareBy({ it.createdAt }, { it.token.id }))
            .groupBy { it.inboundShipmentContainerToken }
        val summary = FulfillmentInboundShipmentSummaryMapper.toSummary(
            session = session,
            dbInboundShipment = dbInboundShipment,
            quantityTotals = quantityTotals,
            skuQuantities = skuQuantities,
        )
        return InboundShipmentDetails(
            summary = summary,
            packageType = dbInboundShipment.packageType,
            packagingStrategy = dbInboundShipment.packagingStrategy,
            dangerousGoodsConfirmed = dbInboundShipment.dangerousGoodsConfirmedAt != null,
            carrier = sortedDbContainers.firstOrNull()?.carrier,
            containers = sortedDbContainers.map { dbContainer ->
                InboundShipmentContainer(
                    token = dbContainer.token.id,
                    containerNumber = dbContainer.containerNumber.toLong(),
                    trackingNumber = dbContainer.trackingCode,
                    items = dbItemsByContainerToken[dbContainer.token].orEmpty().map { dbItem ->
                        InboundShipmentContainer.Item(
                            token = dbItem.token.id,
                            productOptionToken = dbItem.productOptionToken?.id,
                            productToken = dbItem.productToken?.id,
                            expectedQuantity = dbItem.expectedQuantity.toLong(),
                            stowedQuantity = dbItem.stowedQuantity?.toLong(),
                        )
                    },
                )
            },
            lastSubmissionIssues = summary.lastSubmissionIssues,
            arrivedAt = dbInboundShipment.arrivedAt?.millis,
            completedAt = dbInboundShipment.completedAt?.millis,
            cancelledAt = dbInboundShipment.cancelledAt?.millis,
        )
    }
}
