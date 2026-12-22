package com.faire.catalogs.products.inventory.fake

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.inventory.createInventoryLocation
import com.faire.catalogs.proto.inventory.InternalGetInventoryLocationsRequest
import com.faire.catalogs.proto.inventory.InternalGetInventoryLocationsResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.InventoryLocation
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class FakeCatalogsInventoryRPCServiceInternalGetInventoryLocationsBlockingServerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsInventoryRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsInventoryRPCServiceInternalGetInventoryLocationsBlockingServer:
        FakeCatalogsInventoryRPCServiceInternalGetInventoryLocationsBlockingServer

    @Test
    fun `returns all locations of the requested brand ordered by display name`() {
        val brandToken = Token.generate<BRAND>()
        val faireOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val brandOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val faireLocation = serviceEventFixture.createInventoryLocation(
            brandToken = brandToken,
            displayName = "Faire Warehouse",
            managedBy = InventoryLocationManagedBy.FAIRE,
            brandShippingOriginToken = faireOriginToken,
        )
        val brandLocation = serviceEventFixture.createInventoryLocation(
            brandToken = brandToken,
            displayName = "Brand Warehouse",
            managedBy = InventoryLocationManagedBy.BRAND,
            brandShippingOriginToken = brandOriginToken,
        )
        serviceEventFixture.createInventoryLocation(
            brandToken = Token.generate(),
            displayName = "Other Brand Warehouse",
            managedBy = InventoryLocationManagedBy.FAIRE,
            brandShippingOriginToken = Token.generate(),
        )

        val response = getInventoryLocations(brandToken)

        assertThat(response.inventoryLocations).containsExactly(
            InventoryLocation(
                inventoryLocationToken = brandLocation.token.id,
                displayName = "Brand Warehouse",
                brandShippingOriginToken = brandOriginToken.id,
                managedBy = InventoryLocation.ManagedBy.BRAND,
            ),
            InventoryLocation(
                inventoryLocationToken = faireLocation.token.id,
                displayName = "Faire Warehouse",
                brandShippingOriginToken = faireOriginToken.id,
                managedBy = InventoryLocation.ManagedBy.FAIRE,
            ),
        )
    }

    @Test
    fun `returns only the locations managed by the requested manager`() {
        val brandToken = Token.generate<BRAND>()
        val faireLocation = serviceEventFixture.createInventoryLocation(
            brandToken = brandToken,
            displayName = "Faire Warehouse",
            managedBy = InventoryLocationManagedBy.FAIRE,
            brandShippingOriginToken = Token.generate(),
        )
        serviceEventFixture.createInventoryLocation(
            brandToken = brandToken,
            displayName = "Brand Warehouse",
            managedBy = InventoryLocationManagedBy.BRAND,
            brandShippingOriginToken = Token.generate(),
        )

        val response = getInventoryLocations(brandToken, InventoryLocation.ManagedBy.FAIRE)

        assertThat(response.inventoryLocations.map { it.inventoryLocationToken })
            .containsExactly(faireLocation.token.id)
    }

    @Test
    fun `returns a location without a shipping origin`() {
        val brandToken = Token.generate<BRAND>()
        val unmappedLocation = serviceEventFixture.createInventoryLocation(
            brandToken = brandToken,
            displayName = "brand",
            managedBy = InventoryLocationManagedBy.BRAND,
        )

        val response = getInventoryLocations(brandToken)

        assertThat(response.inventoryLocations).containsExactly(
            InventoryLocation(
                inventoryLocationToken = unmappedLocation.token.id,
                displayName = "brand",
                managedBy = InventoryLocation.ManagedBy.BRAND,
            ),
        )
    }

    @Test
    fun `returns no locations for a brand without any`() {
        val response = getInventoryLocations(Token.generate())

        assertThat(response.inventoryLocations).isEmpty()
    }

    private fun getInventoryLocations(
        brandToken: Token<BRAND>,
        managedBy: InventoryLocation.ManagedBy? = null,
    ): InternalGetInventoryLocationsResponse {
        return catalogsInventoryRPCServiceInternalGetInventoryLocationsBlockingServer
            .InternalGetInventoryLocations(
                InternalGetInventoryLocationsRequest(brandToken = brandToken.id, managedBy = managedBy),
            )
    }
}
