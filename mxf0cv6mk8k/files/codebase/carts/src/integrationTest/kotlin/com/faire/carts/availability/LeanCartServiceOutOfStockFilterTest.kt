package com.faire.carts.availability

import com.faire.carts.TestCartsAppModule
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.TestSetupProduct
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
internal class LeanCartServiceOutOfStockFilterTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var outOfStockCartItemTestSetup: OutOfStockCartItemTestSetup

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var product: TestSetupProduct

    @BeforeEach
    fun setup() {
        val setup = outOfStockCartItemTestSetup.create()

        retailerUser = setup.retailerUser
        product = setup.product
    }

    @Test
    @RunJobs
    fun `LeanCartService excludes OOS items when toggle is on`() {
        val leanCart = retailerUser.getLeanCart()
        assertThat(leanCart.cart?.items).isEmpty()
    }
}
