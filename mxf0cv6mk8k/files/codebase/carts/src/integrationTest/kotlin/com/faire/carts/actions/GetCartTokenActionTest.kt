package com.faire.carts.actions

import com.faire.carts.TestCartsAppModule
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartTokenActionTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `returns the retailer cart token`() {
        val retailerUser = retailerUserTesterFactory.create()
        assertThat(retailerUser.getCartToken().cartToken).isEqualTo(retailerUser.cartToken.id)
    }
}
