package com.faire.categories

import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.flash_sales.WarehouseSaleManager
import com.faire.layout.LayoutEntitiesProvider
import com.faire.proto.layout.LayoutRetailer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class LayoutWarehouseSaleEligibilityDataLoaderTest {
    private val mockWarehouseSaleManager = mockk<WarehouseSaleManager>()
    private val mockLayoutEntitiesProvider = mockk<LayoutEntitiesProvider>()

    private val dataLoader = LayoutWarehouseSaleEligibilityDataLoader(
        warehouseSaleManager = mockWarehouseSaleManager,
        layoutEntitiesProvider = mockLayoutEntitiesProvider,
    )

    @Test
    fun `isSaleOn delegates to WarehouseSaleManager`() {
        every { mockWarehouseSaleManager.isSaleOn() } returns true

        assertThat(dataLoader.isSaleOn()).isTrue()
    }

    @Test
    fun `isRetailerEligibleForWarehouseSale returns false when retailer is not found`() {
        val retailerToken = "r_test_retailer".toToken<RETAILER>()
        every { mockLayoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns null

        assertThat(dataLoader.isRetailerEligibleForWarehouseSale(retailerToken)).isFalse()
    }

    @Test
    fun `isRetailerEligibleForWarehouseSale delegates with the retailer's mapped fields`() {
        val retailerToken = "r_test_retailer".toToken<RETAILER>()
        val layoutRetailer = LayoutRetailer(
            token = retailerToken.id,
            ownerUserToken = "u_test_owner",
            countryCode = "USA",
            createdAtMillis = 1609459200000L,
        )
        every { mockLayoutEntitiesProvider.getLayoutRetailer(retailerToken) } returns layoutRetailer
        every {
            mockWarehouseSaleManager.isRetailerEligibleForWarehouseSale(
                retailerOwnerUserToken = "u_test_owner".toToken(),
                retailerCountry = "USA",
                retailerCreatedAt = any(),
            )
        } returns true

        assertThat(dataLoader.isRetailerEligibleForWarehouseSale(retailerToken)).isTrue()
    }
}
