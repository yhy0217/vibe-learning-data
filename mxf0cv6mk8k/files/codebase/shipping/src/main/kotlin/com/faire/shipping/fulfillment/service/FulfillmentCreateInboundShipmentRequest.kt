package com.faire.shipping.fulfillment.service

import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import org.joda.time.LocalDate

data class FulfillmentCreateInboundShipmentRequest(
    val packageType: PackageType,
    val packagingStrategy: PackagingStrategy,
    val expectedArrivalDate: LocalDate,
    val purchaseOrderNumber: String?,
    val containers: List<FulfillmentCreateInboundShipmentContainer>,
)

data class FulfillmentCreateInboundShipmentContainer(
    val trackingCode: String?,
    val items: List<FulfillmentCreateInboundShipmentItem>,
)

data class FulfillmentCreateInboundShipmentItem(
    val vendorInventoryId: String,
    val quantity: Int,
)
