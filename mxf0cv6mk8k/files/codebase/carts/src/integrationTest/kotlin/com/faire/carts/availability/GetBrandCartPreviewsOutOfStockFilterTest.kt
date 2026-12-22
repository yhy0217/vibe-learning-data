package com.faire.carts.availability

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
internal class GetBrandCartPreviewsOutOfStockFilterTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var outOfStockCartItemTestSetup: OutOfStockCartItemTestSetup

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setup() {
        retailerUser = outOfStockCartItemTestSetup.create().retailerUser
    }

    @Test
    @RunJobs
    fun `BrandCartPreview total and minimum-progress exclude OOS items when toggle is on`() {
        val brandCart = retailerUser.getBrandCarts().brandCarts.single()

        assertThat(brandCart.total?.amountCents).isEqualTo(0L)
        // No active items → full brand minimum remains to be reached.
        assertThat(brandCart.amountBelowMinimum?.amountCents)
            .isEqualTo(brandCart.minimumOrderAmount?.amountCents)
    }
}
