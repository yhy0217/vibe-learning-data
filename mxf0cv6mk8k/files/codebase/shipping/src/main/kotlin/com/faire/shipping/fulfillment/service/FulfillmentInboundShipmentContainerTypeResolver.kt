package com.faire.shipping.fulfillment.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.shipping.proto.FulfillmentInboundShipmentContainer.ContainerType

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal object FulfillmentInboundShipmentContainerTypeResolver {
    fun forPackageType(packageType: PackageType): ContainerType = when (packageType) {
        PackageType.BOX -> ContainerType.BOX
        PackageType.PALLET -> ContainerType.PALLET
        PackageType.FLOOR_LOADED_CONTAINER -> ContainerType.FLOOR_LOADED_CONTAINER
        PackageType.PACKAGE_TYPE_UNKNOWN -> ContainerType.CONTAINER_TYPE_UNKNOWN
    }
}
