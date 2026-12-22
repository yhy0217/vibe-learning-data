package com.faire.shipping.fulfillment.service

import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.ContainerType
import org.joda.time.DateTime
import org.joda.time.LocalDate
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.Status as ContainerStatus

data class FulfillmentInboundShipmentResponse(
    val vendorId: String,
    val status: Status,
    val vendorStatus: String,
    val packageType: PackageType,
    val packagingStrategy: PackagingStrategy,
    val expectedArrivalDate: LocalDate?,
    val purchaseOrderNumber: String?,
    val boxLabelsUri: String?,
    val vendorInsertedAt: DateTime,
    val vendorLastUpdatedAt: DateTime,
    val vendorFulfillmentCenter: FulfillmentInboundShipmentFulfillmentCenterResponse,
    val submittedAt: DateTime?,
    val arrivedAt: DateTime?,
    val receivingStartedAt: DateTime?,
    val completedAt: DateTime?,
    val cancelledAt: DateTime?,
    val vendorInventories: List<FulfillmentInboundShipmentVendorInventory> = listOf(),
)

data class FulfillmentInboundShipmentVendorInventory(
    val vendorInventoryId: String,
    val vendorSku: String?,
)

data class FulfillmentInboundShipmentFulfillmentCenterResponse(
    val externalId: String,
    val name: String?,
    val address1: String?,
    val address2: String?,
    val city: String?,
    val country: String?,
    val email: String?,
    val phoneNumber: String?,
    val state: String?,
    val timezone: String?,
    val zipCode: String?,
)

data class FulfillmentInboundShipmentContainerResponse(
    val externalContainerId: String,
    val containerNumber: Int,
    val containerType: ContainerType,
    val status: ContainerStatus,
    val vendorStatus: String,
    val trackingCode: String?,
    val arrivedAt: DateTime?,
    val countingStartedAt: DateTime?,
    val receivedAt: DateTime?,
    val stowedAt: DateTime?,
    val items: List<FulfillmentInboundShipmentItemResponse>,
)

data class FulfillmentInboundShipmentItemResponse(
    val vendorInventoryId: String,
    val vendorSku: String?,
    val vendorProductName: String? = null,
    val expectedQuantity: Int,
    val receivedQuantity: Int,
    val stowedQuantity: Int,
    val lotNumber: String?,
    val lotExpirationDate: LocalDate?,
)

data class FulfillmentInboundShipmentFetchResult(
    val inboundShipment: FulfillmentInboundShipmentResponse,
    val containers: List<FulfillmentInboundShipmentContainerResponse>,
)

data class FulfillmentInboundShipmentListPage(
    val inboundShipments: List<FulfillmentInboundShipmentResponse>,
    val page: Int,
    val pageSize: Int,
    val totalPages: Int? = null,
    val totalCount: Int? = null,
) {
    val pageCount: Int?
        get() {
            if (totalPages != null && totalPages > 0) return totalPages
            val count = totalCount?.takeIf { it >= 0 } ?: return null
            if (pageSize <= 0) return null
            return Math.ceilDiv(count, pageSize)
        }
}
