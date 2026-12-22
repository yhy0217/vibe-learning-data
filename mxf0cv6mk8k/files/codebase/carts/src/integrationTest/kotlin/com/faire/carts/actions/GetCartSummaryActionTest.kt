package com.faire.carts.actions

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.capabilities.RetailerTeamConfiguration
import com.faire.carts.TestCartsAppModule
import com.faire.carts.proto.GetCartSummaryRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.FaireAuthModule
import com.faire.test.ReusableModules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartSummaryActionTest {
    @MiskTestModule
    val module = ReusableModules.combine(
        TestCartsAppModule(bindUserSessionAuthorizationInterceptor = true),
        FaireAuthModule(),
    )

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `rejects a request with no brand tokens`() {
        val retailerUser = retailerUserTesterFactory.create()
        assertThatThrownBy { retailerUser.getCartSummary(brandTokens = listOf()) }.isBadRequest()
    }

    @Test
    fun `forbids a retailer without RETAILER_USE_CART`() {
        val owner = retailerUserTesterFactory.create()
        val retailerWithoutCartAccess = retailerUserTesterFactory.createSubUser(
            retailerToken = owner.retailerToken,
            cartToken = owner.cartToken,
            teamEnums = listOf(RetailerTeamConfiguration.RETAILER_ADMIN.toTeamEnumProto()),
        )

        assertThatThrownBy { retailerWithoutCartAccess.getCartSummary() }.isForbidden()
    }

    @Test
    fun `forbids a retailer without RETAILER_USE_CART over the RPC`() {
        val owner = retailerUserTesterFactory.create()
        val retailerWithoutCartAccess = retailerUserTesterFactory.createSubUser(
            retailerToken = owner.retailerToken,
            cartToken = owner.cartToken,
            teamEnums = listOf(RetailerTeamConfiguration.RETAILER_ADMIN.toTeamEnumProto()),
        )

        assertThatThrownBy { retailerWithoutCartAccess.getCartSummaryOverRpc(GetCartSummaryRequest()) }.isForbidden()
    }
}
