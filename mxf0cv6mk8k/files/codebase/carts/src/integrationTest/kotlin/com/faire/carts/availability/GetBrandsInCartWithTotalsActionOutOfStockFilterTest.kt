package com.faire.carts.availability

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.carts.GetBrandsInCartWithTotalsResponse
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetBrandsInCartWithTotalsActionOutOfStockFilterTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var outOfStockCartItemTestSetup: OutOfStockCartItemTestSetup

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        val setup = outOfStockCartItemTestSetup.create(withBrandProfileImage = true)
        retailerUser = setup.retailerUser
        brand = setup.brand
    }

    @Test
    @RunJobs
    fun `GetBrandsInCartWithTotalsAction excludes OOS items when toggle is on`() {
        assertThat(getBrandsInCartWithTotals().brandInfo).isEmpty()
    }

    private fun getBrandsInCartWithTotals(): GetBrandsInCartWithTotalsResponse {
        return retailerUser.getBrandsInCartWithTotals(
            cartToken = retailerUser.cartToken,
        )
    }
}
