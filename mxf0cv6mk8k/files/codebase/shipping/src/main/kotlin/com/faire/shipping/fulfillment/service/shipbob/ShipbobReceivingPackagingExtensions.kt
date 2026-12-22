package com.faire.shipping.fulfillment.service.shipbob

import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.vendor.shipbob.models.ShipbobReceivingBoxPackagingType
import com.faire.vendor.shipbob.models.ShipbobReceivingPackageType

/** A null receiver is Gson's signal that ShipBob sent a value it does not recognize. */
internal fun ShipbobReceivingPackageType?.toPackageType(): PackageType = when (this) {
    ShipbobReceivingPackageType.PACKAGE -> PackageType.BOX
    ShipbobReceivingPackageType.PALLET -> PackageType.PALLET
    ShipbobReceivingPackageType.FLOOR_LOADED_CONTAINER -> PackageType.FLOOR_LOADED_CONTAINER
    null -> PackageType.PACKAGE_TYPE_UNKNOWN
}

internal fun ShipbobReceivingBoxPackagingType?.toPackagingStrategy(): PackagingStrategy = when (this) {
    ShipbobReceivingBoxPackagingType.EVERYTHING_IN_ONE_BOX -> PackagingStrategy.EVERYTHING_IN_ONE_CONTAINER
    ShipbobReceivingBoxPackagingType.ONE_SKU_PER_BOX -> PackagingStrategy.ONE_SKU_PER_CONTAINER
    ShipbobReceivingBoxPackagingType.MULTIPLE_SKU_PER_BOX -> PackagingStrategy.MULTIPLE_SKUS_PER_CONTAINER
    null -> PackagingStrategy.PACKAGING_STRATEGY_UNKNOWN
}

internal fun PackageType.toShipbobReceivingPackageType(): ShipbobReceivingPackageType = when (this) {
    PackageType.BOX -> ShipbobReceivingPackageType.PACKAGE
    PackageType.PALLET -> ShipbobReceivingPackageType.PALLET
    PackageType.FLOOR_LOADED_CONTAINER -> ShipbobReceivingPackageType.FLOOR_LOADED_CONTAINER
    PackageType.PACKAGE_TYPE_UNKNOWN -> error("Cannot send package type $this to ShipBob")
}

internal fun PackagingStrategy.toShipbobReceivingBoxPackagingType(): ShipbobReceivingBoxPackagingType = when (this) {
    PackagingStrategy.EVERYTHING_IN_ONE_CONTAINER -> ShipbobReceivingBoxPackagingType.EVERYTHING_IN_ONE_BOX
    PackagingStrategy.ONE_SKU_PER_CONTAINER -> ShipbobReceivingBoxPackagingType.ONE_SKU_PER_BOX
    PackagingStrategy.MULTIPLE_SKUS_PER_CONTAINER -> ShipbobReceivingBoxPackagingType.MULTIPLE_SKU_PER_BOX
    PackagingStrategy.PACKAGING_STRATEGY_UNKNOWN -> error("Cannot send packaging strategy $this to ShipBob")
}
