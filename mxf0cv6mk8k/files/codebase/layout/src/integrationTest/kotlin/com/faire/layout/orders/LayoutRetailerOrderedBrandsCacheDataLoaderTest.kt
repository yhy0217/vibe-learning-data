package com.faire.layout.orders

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.Order
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutRetailerOrderedBrandsCacheDataLoaderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var dataLoader: RetailerOrderedBrandsCache.DataLoader

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: Clock

    private lateinit var retailerToken: Token<RETAILER>

    @BeforeEach
    fun setUp() {
        retailerToken = Token.generate()
    }

    @Test
    fun `computeRetailerBrandsInfo sources firstOrderedAt from the order createdAt, not the brand order`() {
        val brand = testSetupHelper.createBrand()
        val orderCreatedAt = clock.currentDateTime().minusDays(10)
        orderedBrand(
            brand.token,
            orderCreatedAt = orderCreatedAt,
            brandOrderCreatedAt = orderCreatedAt.plusDays(4),
        )

        val info = dataLoader.computeRetailerBrandsInfo(retailerToken, cutoffDate = null)

        assertThat(info).hasSize(1)
        assertThat(info.single().token).isEqualTo(brand.token)
        assertThat(info.single().firstOrderedAt).isEqualTo(orderCreatedAt)
    }

    @Test
    fun `computeRetailerBrandsInfo takes the earliest order createdAt per brand`() {
        val brand = testSetupHelper.createBrand()
        val earliest = clock.currentDateTime().minusDays(10)
        orderedBrand(brand.token, orderCreatedAt = earliest.plusDays(5))
        orderedBrand(brand.token, orderCreatedAt = earliest)
        orderedBrand(brand.token, orderCreatedAt = earliest.plusDays(9))

        val info = dataLoader.computeRetailerBrandsInfo(retailerToken, cutoffDate = null)

        assertThat(info.single().firstOrderedAt).isEqualTo(earliest)
    }

    @Test
    fun `excludes brands whose order is not in PROCESSING state`() {
        val processingBrand = testSetupHelper.createBrand()
        val nonProcessingBrand = testSetupHelper.createBrand()
        orderedBrand(processingBrand.token, orderState = Order.State.PROCESSING)
        orderedBrand(nonProcessingBrand.token, orderState = Order.State.CANCELED)

        assertThat(dataLoader.computeRetailerBrands(retailerToken, cutoffDate = null))
            .containsExactly(processingBrand.token)
        assertThat(dataLoader.computeRetailerBrandsInfo(retailerToken, cutoffDate = null).map { it.token })
            .containsExactly(processingBrand.token)
    }

    @Test
    fun `excludes canceled and sample brand orders`() {
        val includedBrand = testSetupHelper.createBrand()
        val canceledBrand = testSetupHelper.createBrand()
        val sampleBrand = testSetupHelper.createBrand()
        orderedBrand(includedBrand.token)
        orderedBrand(canceledBrand.token, brandOrderState = BrandOrder.State.CANCELED)
        orderedBrand(sampleBrand.token, isSampleOrder = true)

        assertThat(dataLoader.computeRetailerBrands(retailerToken, cutoffDate = null))
            .containsExactly(includedBrand.token)
    }

    @Test
    fun `cutoffDate filters on the order createdAt`() {
        val beforeCutoffBrand = testSetupHelper.createBrand()
        val afterCutoffBrand = testSetupHelper.createBrand()
        val cutoff = clock.currentDateTime().minusDays(5)
        orderedBrand(beforeCutoffBrand.token, orderCreatedAt = cutoff.minusDays(1))
        orderedBrand(afterCutoffBrand.token, orderCreatedAt = cutoff.plusDays(1))

        assertThat(dataLoader.computeRetailerBrands(retailerToken, cutoffDate = cutoff))
            .containsExactly(beforeCutoffBrand.token)
    }

    private fun orderedBrand(
        brandToken: Token<BRAND>,
        orderState: Order.State = Order.State.PROCESSING,
        orderCreatedAt: DateTime = clock.currentDateTime(),
        brandOrderState: BrandOrder.State = BrandOrder.State.NEW,
        isSampleOrder: Boolean = false,
        brandOrderCreatedAt: DateTime = clock.currentDateTime(),
    ) {
        val order = testSetupHelper.createOrder(
            retailerToken = retailerToken,
            state = orderState,
            createdAt = orderCreatedAt,
        )
        testSetupHelper.createBrandOrder(
            retailerToken = retailerToken,
            brandToken = brandToken,
            state = brandOrderState,
            isSampleOrder = isSampleOrder,
            orderToken = order.token,
            createdAt = brandOrderCreatedAt,
        )
    }
}
