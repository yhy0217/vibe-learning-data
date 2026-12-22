package com.faire.carts.actions

import com.faire.api.isForbidden
import com.faire.capabilities.RetailerTeamConfiguration
import com.faire.capabilities.ServiceAccountTeamConfiguration
import com.faire.carts.TestCartsAppModule
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.misk.authentication.FaireAuthModule
import com.faire.test.ReusableModules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class RetailerUseCartCapabilityTest {
    @MiskTestModule
    val module = ReusableModules.combine(
        TestCartsAppModule(bindUserSessionAuthorizationInterceptor = true),
        FaireAuthModule(),
    )

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `allows an AI Tools delegated session to read the Faire Source cart`() {
        val owner = retailerUserTesterFactory.create()
        val aiToolsSession = createAiToolsSession(owner)

        with(aiToolsSession.getFaireSourceCart(owner.cartToken)) {
            assertThat(minimumOrderAmount).isEqualToUSD(50_00L)
            assertThat(amountBelowMinimum).isEqualTo(minimumOrderAmount)
        }
    }

    @Test
    fun `forbids a retailer without RETAILER_USE_CART from reading the Faire Source cart`() {
        val owner = retailerUserTesterFactory.create()
        val retailerWithoutCartAccess = createRetailerWithoutCartAccess(owner)

        assertThatThrownBy { retailerWithoutCartAccess.getFaireSourceCart(owner.cartToken) }.isForbidden()
    }

    @Test
    fun `allows an AI Tools delegated session to read the Faire Source cart preview`() {
        val owner = retailerUserTesterFactory.create()
        val aiToolsSession = createAiToolsSession(owner)

        assertThat(aiToolsSession.getFaireSourceCartPreview().preview).isNull()
    }

    @Test
    fun `forbids a retailer without RETAILER_USE_CART from reading the Faire Source cart preview`() {
        val owner = retailerUserTesterFactory.create()
        val retailerWithoutCartAccess = createRetailerWithoutCartAccess(owner)

        assertThatThrownBy { retailerWithoutCartAccess.getFaireSourceCartPreview() }.isForbidden()
    }

    @Test
    fun `allows an AI Tools delegated session to read brand carts`() {
        val owner = retailerUserTesterFactory.create()
        val aiToolsSession = createAiToolsSession(owner)

        assertThat(aiToolsSession.getBrandCarts().brandCarts).isEmpty()
    }

    @Test
    fun `forbids a retailer without RETAILER_USE_CART from reading brand carts`() {
        val owner = retailerUserTesterFactory.create()
        val retailerWithoutCartAccess = createRetailerWithoutCartAccess(owner)

        assertThatThrownBy { retailerWithoutCartAccess.getBrandCarts() }.isForbidden()
    }

    private fun createAiToolsSession(owner: RetailerUserTester): RetailerUserTester {
        return retailerUserTesterFactory.createSubUser(
            retailerToken = owner.retailerToken,
            cartToken = owner.cartToken,
            teamEnums = listOf(ServiceAccountTeamConfiguration.SERVICE_ACCOUNT_AI_TOOLS.toTeamEnumProto()),
        )
    }

    private fun createRetailerWithoutCartAccess(owner: RetailerUserTester): RetailerUserTester {
        return retailerUserTesterFactory.createSubUser(
            retailerToken = owner.retailerToken,
            cartToken = owner.cartToken,
            teamEnums = listOf(RetailerTeamConfiguration.RETAILER_ADMIN.toTeamEnumProto()),
        )
    }
}
