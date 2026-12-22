package com.faire.shipping.fulfillment.service.shipbob

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.InboundShipmentPackageType.PackageType
import com.faire.proto.shipping.InboundShipmentPackagingStrategy.PackagingStrategy
import com.faire.vendor.shipbob.models.ShipbobReceivingBoxPackagingType
import com.faire.vendor.shipbob.models.ShipbobReceivingPackageType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobReceivingPackagingExtensionsTest {

    @Test
    fun `maps every package type`() {
        assertThat(ShipbobReceivingPackageType.PACKAGE.toPackageType()).isEqualTo(PackageType.BOX)
        assertThat(ShipbobReceivingPackageType.PALLET.toPackageType()).isEqualTo(PackageType.PALLET)
        assertThat(ShipbobReceivingPackageType.FLOOR_LOADED_CONTAINER.toPackageType())
            .isEqualTo(PackageType.FLOOR_LOADED_CONTAINER)
    }

    @Test
    fun `maps every packaging strategy`() {
        assertThat(ShipbobReceivingBoxPackagingType.EVERYTHING_IN_ONE_BOX.toPackagingStrategy())
            .isEqualTo(PackagingStrategy.EVERYTHING_IN_ONE_CONTAINER)
        assertThat(ShipbobReceivingBoxPackagingType.ONE_SKU_PER_BOX.toPackagingStrategy())
            .isEqualTo(PackagingStrategy.ONE_SKU_PER_CONTAINER)
        assertThat(ShipbobReceivingBoxPackagingType.MULTIPLE_SKU_PER_BOX.toPackagingStrategy())
            .isEqualTo(PackagingStrategy.MULTIPLE_SKUS_PER_CONTAINER)
    }

    @Test
    fun `a value Gson did not recognize maps to unknown`() {
        assertThat(null.toPackageType()).isEqualTo(PackageType.PACKAGE_TYPE_UNKNOWN)
        assertThat(null.toPackagingStrategy()).isEqualTo(PackagingStrategy.PACKAGING_STRATEGY_UNKNOWN)
    }
}
