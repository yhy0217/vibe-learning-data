package com.faire.shipping.fulfillment.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.ContainerType
import org.joda.time.DateTime
import org.joda.time.LocalDate
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.Status as ContainerStatus

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal object FulfillmentInboundShipmentVendorResponseFactory {
    const val EXTERNAL_ID = "wro_123"
    const val EXTERNAL_FULFILLMENT_CENTER_ID = "fc_1"
    const val EXTERNAL_CONTAINER_ID = "box_100"
    const val OTHER_EXTERNAL_CONTAINER_ID = "box_200"
    const val CONTAINER_NUMBER = 1
    const val OTHER_CONTAINER_NUMBER = 2
    const val VENDOR_STATUS = "Awaiting"
    const val PURCHASE_ORDER_NUMBER = "PO-1"
    const val BOX_LABELS_URI = "https://shipbob.com/labels/100234.pdf"
    const val TRACKING_CODE = "1Z999AA10123456784"
    const val VENDOR_INVENTORY_ID = "inv_100"
    const val OTHER_VENDOR_INVENTORY_ID = "inv_200"
    const val VENDOR_SKU = "SKU-100"
    const val VENDOR_PRODUCT_NAME = "Obnoxious red horse"
    const val LOT_NUMBER = "LOT-A"
    const val EXPECTED_QUANTITY = 4
    const val RECEIVED_QUANTITY = 3
    const val STOWED_QUANTITY = 2

    val EXPECTED_ARRIVAL_DATE = LocalDate(2026, 2, 1)
    val VENDOR_INSERTED_AT = DateTime(2026, 1, 10, 12, 0)
    val VENDOR_UPDATED_AT = DateTime(2026, 1, 15, 12, 0)
    val LAST_SYNCED_AT = DateTime(2026, 8, 26, 11, 0)
    val LOT_EXPIRATION_DATE = LocalDate(2028, 5, 3)
    val VENDOR_FULFILLMENT_CENTER = FulfillmentInboundShipmentFulfillmentCenterResponse(
        externalId = EXTERNAL_FULFILLMENT_CENTER_ID,
        name = null,
        address1 = null,
        address2 = null,
        city = null,
        country = null,
        email = null,
        phoneNumber = null,
        state = null,
        timezone = null,
        zipCode = null,
    )

    fun vendorInboundShipment(
        vendorId: String = EXTERNAL_ID,
        status: Status = Status.AWAITING,
        vendorStatus: String = VENDOR_STATUS,
        vendorLastUpdatedAt: DateTime = VENDOR_UPDATED_AT,
        purchaseOrderNumber: String? = PURCHASE_ORDER_NUMBER,
        boxLabelsUri: String? = BOX_LABELS_URI,
        arrivedAt: DateTime? = null,
        receivingStartedAt: DateTime? = null,
        completedAt: DateTime? = null,
        cancelledAt: DateTime? = null,
        expectedArrivalDate: LocalDate? = EXPECTED_ARRIVAL_DATE,
    ): FulfillmentInboundShipmentResponse = FulfillmentInboundShipmentResponse(
        vendorId = vendorId,
        status = status,
        vendorStatus = vendorStatus,
        packageType = PackageType.BOX,
        packagingStrategy = PackagingStrategy.ONE_SKU_PER_CONTAINER,
        expectedArrivalDate = expectedArrivalDate,
        purchaseOrderNumber = purchaseOrderNumber,
        boxLabelsUri = boxLabelsUri,
        vendorInsertedAt = VENDOR_INSERTED_AT,
        vendorLastUpdatedAt = vendorLastUpdatedAt,
        vendorFulfillmentCenter = VENDOR_FULFILLMENT_CENTER,
        submittedAt = null,
        arrivedAt = arrivedAt,
        receivingStartedAt = receivingStartedAt,
        completedAt = completedAt,
        cancelledAt = cancelledAt,
    )

    fun vendorContainer(
        externalContainerId: String = EXTERNAL_CONTAINER_ID,
        containerNumber: Int = CONTAINER_NUMBER,
        containerType: ContainerType = ContainerType.BOX,
        status: ContainerStatus = ContainerStatus.AWAITING,
        vendorStatus: String = VENDOR_STATUS,
        trackingCode: String? = TRACKING_CODE,
        arrivedAt: DateTime? = null,
        countingStartedAt: DateTime? = null,
        receivedAt: DateTime? = null,
        stowedAt: DateTime? = null,
        items: List<FulfillmentInboundShipmentItemResponse> = listOf(),
    ): FulfillmentInboundShipmentContainerResponse = FulfillmentInboundShipmentContainerResponse(
        externalContainerId = externalContainerId,
        containerNumber = containerNumber,
        containerType = containerType,
        status = status,
        vendorStatus = vendorStatus,
        trackingCode = trackingCode,
        arrivedAt = arrivedAt,
        countingStartedAt = countingStartedAt,
        receivedAt = receivedAt,
        stowedAt = stowedAt,
        items = items,
    )

    fun vendorItem(
        vendorInventoryId: String = VENDOR_INVENTORY_ID,
        vendorSku: String? = VENDOR_SKU,
        vendorProductName: String? = null,
        expectedQuantity: Int = EXPECTED_QUANTITY,
        receivedQuantity: Int = RECEIVED_QUANTITY,
        stowedQuantity: Int = STOWED_QUANTITY,
        lotNumber: String? = LOT_NUMBER,
        lotExpirationDate: LocalDate? = LOT_EXPIRATION_DATE,
    ): FulfillmentInboundShipmentItemResponse = FulfillmentInboundShipmentItemResponse(
        vendorInventoryId = vendorInventoryId,
        vendorSku = vendorSku,
        vendorProductName = vendorProductName,
        expectedQuantity = expectedQuantity,
        receivedQuantity = receivedQuantity,
        stowedQuantity = stowedQuantity,
        lotNumber = lotNumber,
        lotExpirationDate = lotExpirationDate,
    )

    fun vendorInboundShipmentListPage(
        inboundShipments: List<FulfillmentInboundShipmentResponse> = listOf(),
        page: Int = 1,
        pageSize: Int = FulfillmentVendorClient.PAGE_SIZE_DEFAULT,
        totalPages: Int? = null,
        totalCount: Int? = null,
    ): FulfillmentInboundShipmentListPage = FulfillmentInboundShipmentListPage(
        inboundShipments = inboundShipments,
        page = page,
        pageSize = pageSize,
        totalPages = totalPages,
        totalCount = totalCount,
    )
}
