package com.faire.carts.availability

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartListSummaryOutOfStockFilterTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var outOfStockCartItemTestSetup: OutOfStockCartItemTestSetup

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        val data = outOfStockCartItemTestSetup.create()
        retailerUser = data.retailerUser
        brand = data.brand
    }

    @Test
    @RunJobs
    fun `cart-list summary footer total excludes OOS dollars when toggle is on`() {
        val response = retailerUser.getCartListSummary(brandTokens = listOf(brand.token))

        // Cart's only item is OOS → no checkoutable dollars contribute to the footer.
        assertThat(response.total?.amountCents ?: 0L).isEqualTo(0L)
    }
}
