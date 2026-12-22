package com.faire.shipping.fulfillment.service.shipbob

import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentContainerResponse
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentContainerTypeResolver
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentFulfillmentCenterResponse
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentItemQuantities
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentItemResponse
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentResponse
import com.faire.shipping.fulfillment.service.FulfillmentInboundShipmentVendorInventory
import com.faire.vendor.shipbob.models.ShipbobReceivingBox
import com.faire.vendor.shipbob.models.ShipbobReceivingBoxStatus
import com.faire.vendor.shipbob.models.ShipbobReceivingBoxStatus.COMPLETED
import com.faire.vendor.shipbob.models.ShipbobReceivingBoxStatus.INTERNAL_TRANSFER
import com.faire.vendor.shipbob.models.ShipbobReceivingBoxStatus.STOWING
import com.faire.vendor.shipbob.models.ShipbobReceivingFulfillmentCenter
import com.faire.vendor.shipbob.models.ShipbobReceivingInventoryQuantity
import com.faire.vendor.shipbob.models.ShipbobReceivingStatus
import com.faire.vendor.shipbob.models.ShipbobReceivingStatusHistoryEntry
import com.faire.vendor.shipbob.models.ShipbobWarehouseReceivingOrder
import org.joda.time.DateTime
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.Status as ContainerStatus

internal object ShipbobInboundShipmentResponseMapper {
    fun toInboundShipment(
        shipbobReceivingOrder: ShipbobWarehouseReceivingOrder,
    ): FulfillmentInboundShipmentResponse {
        val headerQuantities = toHeaderQuantities(shipbobReceivingOrder.inventoryQuantities)
        val timestamps = lifecycleTimestamps(shipbobReceivingOrder.statusHistory, headerQuantities)

        return FulfillmentInboundShipmentResponse(
            vendorId = shipbobReceivingOrder.id.toString(),
            status = toStatus(shipbobReceivingOrder.status, headerQuantities),
            vendorStatus = shipbobReceivingOrder.status,
            packageType = shipbobReceivingOrder.packageType.toPackageType(),
            packagingStrategy = shipbobReceivingOrder.boxPackagingType.toPackagingStrategy(),
            expectedArrivalDate = shipbobReceivingOrder.expectedArrivalDate.toUtcLocalDateOrNullIfUnset(),
            purchaseOrderNumber = shipbobReceivingOrder.purchaseOrderNumber,
            boxLabelsUri = shipbobReceivingOrder.boxLabelsUri,
            vendorInsertedAt = shipbobReceivingOrder.insertDate.toUtcDateTime(),
            vendorLastUpdatedAt = shipbobReceivingOrder.lastUpdatedDate.toUtcDateTime(),
            vendorFulfillmentCenter = shipbobReceivingOrder.fulfillmentCenter.toResponse(),
            submittedAt = null,
            arrivedAt = timestamps.arrivedAt,
            receivingStartedAt = timestamps.receivingStartedAt,
            completedAt = timestamps.completedAt,
            cancelledAt = timestamps.cancelledAt,
            vendorInventories = shipbobReceivingOrder.inventoryQuantities.orEmpty().map { quantity ->
                FulfillmentInboundShipmentVendorInventory(
                    vendorInventoryId = quantity.inventoryId.toString(),
                    vendorSku = quantity.sku,
                )
            },
        )
    }

    fun toContainers(
        inboundShipment: FulfillmentInboundShipmentResponse,
        boxes: List<ShipbobReceivingBox>,
    ): List<FulfillmentInboundShipmentContainerResponse> {
        val skuByInventoryId = inboundShipment.vendorInventories.associate { inventory ->
            inventory.vendorInventoryId to inventory.vendorSku
        }
        val containerType = FulfillmentInboundShipmentContainerTypeResolver.forPackageType(inboundShipment.packageType)

        return boxes.map { box ->
            val boxStatus = ShipbobReceivingBoxStatus.fromVendorValue(box.boxStatus)
            // ShipBob overwrites a box's received_date as it moves. It is first set when counting finishes (the box
            // is then InternalTransfer at a hub, or Stowing), and is replaced with the time stowing finished once the
            // box is Completed. So it is our received time only before Completed, and our stowed time after.
            val receivedDate = box.receivedDate?.toUtcDateTime()
            FulfillmentInboundShipmentContainerResponse(
                externalContainerId = box.boxId.toString(),
                containerNumber = box.boxNumber,
                containerType = containerType,
                status = boxStatus?.toContainerStatus() ?: ContainerStatus.STATUS_UNKNOWN,
                vendorStatus = box.boxStatus,
                trackingCode = box.trackingNumber,
                arrivedAt = box.arrivedDate?.toUtcDateTime(),
                countingStartedAt = box.countingStartedDate?.toUtcDateTime(),
                receivedAt = receivedDate?.takeIf { boxStatus == STOWING || boxStatus == INTERNAL_TRANSFER },
                stowedAt = receivedDate?.takeIf { boxStatus == COMPLETED },
                items = box.boxItems.orEmpty().map { item ->
                    FulfillmentInboundShipmentItemResponse(
                        vendorInventoryId = item.inventoryId.toString(),
                        vendorSku = skuByInventoryId[item.inventoryId.toString()],
                        expectedQuantity = item.quantity,
                        receivedQuantity = item.receivedQuantity,
                        stowedQuantity = item.stowedQuantity,
                        lotNumber = item.lotNumber,
                        lotExpirationDate = item.lotDate?.toUtcLocalDate(),
                    )
                },
            )
        }
    }

    private fun toStatus(
        vendorStatus: String?,
        headerQuantities: List<FulfillmentInboundShipmentItemQuantities>,
    ): Status = ShipbobReceivingStatus.fromVendorValue(vendorStatus)?.toInboundShipmentStatus(headerQuantities) ?: Status.STATUS_UNKNOWN

    private fun toHeaderQuantities(
        inventoryQuantities: List<ShipbobReceivingInventoryQuantity>?,
    ): List<FulfillmentInboundShipmentItemQuantities> = inventoryQuantities.orEmpty().map { quantity ->
        FulfillmentInboundShipmentItemQuantities(
            expectedQuantity = quantity.expectedQuantity,
            stowedQuantity = quantity.stowedQuantity,
        )
    }

    private fun lifecycleTimestamps(
        statusHistory: List<ShipbobReceivingStatusHistoryEntry>?,
        headerQuantities: List<FulfillmentInboundShipmentItemQuantities>,
    ): LifecycleTimestamps {
        var arrivedAt: DateTime? = null
        var receivingStartedAt: DateTime? = null
        var completedAt: DateTime? = null
        var cancelledAt: DateTime? = null

        for (entry in statusHistory.orEmpty()) {
            val recordedAt = entry.timestamp.toUtcDateTime()
            when (toStatus(entry.status, headerQuantities)) {
                Status.ARRIVED -> arrivedAt = earlier(arrivedAt, recordedAt)
                Status.RECEIVING -> receivingStartedAt = earlier(receivingStartedAt, recordedAt)
                Status.COMPLETED_WITH_DISCREPANCIES,
                Status.COMPLETED_WITHOUT_DISCREPANCIES,
                -> completedAt = earlier(completedAt, recordedAt)
                Status.CANCELLED -> cancelledAt = earlier(cancelledAt, recordedAt)
                Status.AWAITING,
                Status.SUBMITTED,
                Status.DRAFT,
                Status.FAILED,
                Status.STATUS_UNKNOWN,
                -> Unit
            }
        }

        return LifecycleTimestamps(
            arrivedAt = arrivedAt,
            receivingStartedAt = receivingStartedAt,
            completedAt = completedAt,
            cancelledAt = cancelledAt,
        )
    }

    private fun earlier(current: DateTime?, candidate: DateTime): DateTime =
        if (current == null || candidate.isBefore(current)) candidate else current
}

private data class LifecycleTimestamps(
    val arrivedAt: DateTime?,
    val receivingStartedAt: DateTime?,
    val completedAt: DateTime?,
    val cancelledAt: DateTime?,
)

private fun ShipbobReceivingFulfillmentCenter.toResponse(): FulfillmentInboundShipmentFulfillmentCenterResponse {
    return FulfillmentInboundShipmentFulfillmentCenterResponse(
        externalId = id.toString(),
        name = name,
        address1 = address1,
        address2 = address2,
        city = city,
        country = country,
        email = email,
        phoneNumber = phoneNumber,
        state = state,
        timezone = timezone,
        zipCode = zipCode,
    )
}
