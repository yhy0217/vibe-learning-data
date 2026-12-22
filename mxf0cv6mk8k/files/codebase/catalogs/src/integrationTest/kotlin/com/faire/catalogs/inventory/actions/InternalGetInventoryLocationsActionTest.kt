package com.faire.catalogs.inventory.actions

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.endpoint.InternalGetInventoryLocationsAction
import com.faire.catalogs.inventory.service.InventoryLocationService
import com.faire.catalogs.proto.inventory.InternalGetInventoryLocationsRequest
import com.faire.catalogs.proto.inventory.InternalGetInventoryLocationsResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.InventoryLocation
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INTERNAL_API_INVENTORY)
internal class InternalGetInventoryLocationsActionTest {
    @MiskTestModule
    val module = TestCatalogsAppModule

    @Inject
    private lateinit var action: InternalGetInventoryLocationsAction

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var inventoryLocationService: InventoryLocationService

    @Test
    fun `returns all locations of the requested brand ordered by display name`() {
        val brandToken = Token.generate<BRAND>()
        val faireOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val brandOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()
        val faireLocationToken = createLocation(
            brandToken = brandToken,
            brandShippingOriginToken = faireOriginToken,
            displayName = "Faire Warehouse",
            managedBy = InventoryLocationManagedBy.FAIRE,
        )
        val brandLocationToken = createLocation(
            brandToken = brandToken,
            brandShippingOriginToken = brandOriginToken,
            displayName = "Brand Warehouse",
            managedBy = InventoryLocationManagedBy.BRAND,
        )
        createLocation(
            brandToken = Token.generate(),
            brandShippingOriginToken = Token.generate(),
            displayName = "Other Brand Warehouse",
            managedBy = InventoryLocationManagedBy.FAIRE,
        )

        val response = getInventoryLocations(brandToken)

        assertThat(response.inventoryLocations).containsExactly(
            InventoryLocation(
                inventoryLocationToken = brandLocationToken.id,
                displayName = "Brand Warehouse",
                brandShippingOriginToken = brandOriginToken.id,
                managedBy = InventoryLocation.ManagedBy.BRAND,
            ),
            InventoryLocation(
                inventoryLocationToken = faireLocationToken.id,
                displayName = "Faire Warehouse",
                brandShippingOriginToken = faireOriginToken.id,
                managedBy = InventoryLocation.ManagedBy.FAIRE,
            ),
        )
    }

    @Test
    fun `returns only the locations managed by the requested manager`() {
        val brandToken = Token.generate<BRAND>()
        val faireLocationToken = createLocation(
            brandToken = brandToken,
            brandShippingOriginToken = Token.generate(),
            displayName = "Faire Warehouse",
            managedBy = InventoryLocationManagedBy.FAIRE,
        )
        createLocation(
            brandToken = brandToken,
            brandShippingOriginToken = Token.generate(),
            displayName = "Brand Warehouse",
            managedBy = InventoryLocationManagedBy.BRAND,
        )

        val response = getInventoryLocations(brandToken, InventoryLocation.ManagedBy.FAIRE)

        assertThat(response.inventoryLocations.map { it.inventoryLocationToken })
            .containsExactly(faireLocationToken.id)
    }

    @Test
    fun `returns a location without a shipping origin`() {
        val brandToken = Token.generate<BRAND>()
        val unmappedLocationToken = transactor.callPrimary { session ->
            inventoryLocationService.findOrCreate(session, brandToken).token
        }

        val response = getInventoryLocations(brandToken)

        assertThat(response.inventoryLocations).containsExactly(
            InventoryLocation(
                inventoryLocationToken = unmappedLocationToken.id,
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
        return action.InternalGetInventoryLocations(
            InternalGetInventoryLocationsRequest(brandToken = brandToken.id, managedBy = managedBy),
        )
    }

    private fun createLocation(
        brandToken: Token<BRAND>,
        brandShippingOriginToken: Token<BRAND_SHIPPING_ORIGIN>,
        displayName: String,
        managedBy: InventoryLocationManagedBy,
    ): Token<INVENTORY_LOCATION> {
        return transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = brandShippingOriginToken,
                displayName = displayName,
                managedBy = managedBy,
            ).token
        }
    }
}
