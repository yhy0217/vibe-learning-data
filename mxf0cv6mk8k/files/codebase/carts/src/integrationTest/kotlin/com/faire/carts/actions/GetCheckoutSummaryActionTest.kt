package com.faire.carts.actions

import com.faire.api.isForbidden
import com.faire.api.isTooManyRequests
import com.faire.capabilities.RetailerTeamConfiguration
import com.faire.carts.CalculatedOrderStub
import com.faire.carts.TestCartsAppModule
import com.faire.carts.proto.GetCheckoutSummaryRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.misk.authentication.FaireAuthModule
import com.faire.orders.FakeInternalOrderCalculatorServiceApi
import com.faire.persistence.redis.FakeRedisClient
import com.faire.ratelimit.RateLimitConfiguration
import com.faire.test.ReusableModules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val ORDER_SIGNATURE = "order-signature"
private const val PROMO_CODE = "WELCOME"

@MiskTest(startService = true)
@TagProductArea(ProductArea.CHECKOUT)
internal class GetCheckoutSummaryActionTest {
    @MiskTestModule
    val module = ReusableModules.combine(
        TestCartsAppModule(bindUserSessionAuthorizationInterceptor = true),
        FaireAuthModule(),
    )

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var redisClient: FakeRedisClient

    @Inject
    private lateinit var internalOrderCalculatorServiceApi: FakeInternalOrderCalculatorServiceApi

    @Inject
    private lateinit var calculatedOrderStub: CalculatedOrderStub

    @BeforeEach
    fun resetRateLimiterState() {
        redisClient.reset()
    }

    @Test
    fun `serves the checkout summary assembled from the calculator RPC`() {
        val retailerUser = retailerUserTesterFactory.create()
        stubCalculatorResponse(retailerUser)

        val summary = retailerUser.getCheckoutSummary()

        assertThat(summary.cartToken).isEqualTo(retailerUser.cartToken.id)
        assertThat(summary.orderSignature).isEqualTo(ORDER_SIGNATURE)
        assertThat(summary.isCheckoutBlocked).isTrue()
    }

    @Test
    fun `forbids a retailer without RETAILER_USE_CART`() {
        val owner = retailerUserTesterFactory.create()
        val retailerWithoutCartAccess = retailerUserTesterFactory.createSubUser(
            retailerToken = owner.retailerToken,
            cartToken = owner.cartToken,
            teamEnums = listOf(RetailerTeamConfiguration.RETAILER_ADMIN.toTeamEnumProto()),
        )

        assertThatThrownBy { retailerWithoutCartAccess.getCheckoutSummary() }.isForbidden()
    }

    @Test
    fun `accepts only counting selected items for a retailer in the Faire Source product cart experiment`() {
        val retailerUser = retailerUserTesterFactory.create()
        stubCalculatorResponse(retailerUser)

        assertThat(retailerUser.getCheckoutSummary(includeOnlySelectedItems = true).orderSignature)
            .isEqualTo(ORDER_SIGNATURE)
    }

    @Test
    fun `serves the checkout summary over RPC and forwards the request to the calculator`() {
        val retailerUser = retailerUserTesterFactory.create()
        stubCalculatorResponse(retailerUser)

        val summary = retailerUser.getCheckoutSummaryOverRpc(GetCheckoutSummaryRequest(promoCodes = listOf(PROMO_CODE)))

        assertThat(summary.orderSignature).isEqualTo(ORDER_SIGNATURE)
        assertThat(internalOrderCalculatorServiceApi.lastRequest!!.cartToken).isEqualTo(retailerUser.cartToken.id)
        assertThat(internalOrderCalculatorServiceApi.lastRequest!!.options!!.promoCodes).containsExactly(PROMO_CODE)
    }

    @Test
    fun `rate limits checkout summary requests per IP`() {
        val retailerUser = retailerUserTesterFactory.create()
        stubCalculatorResponse(retailerUser)

        repeat(RateLimitConfiguration.CHECKOUT_SUMMARY_PER_SECOND.allowedCount.toInt()) {
            retailerUser.getCheckoutSummary()
        }

        assertThatThrownBy { retailerUser.getCheckoutSummary() }.isTooManyRequests("Cannot get checkout-summary")
    }

    private fun stubCalculatorResponse(retailerUser: RetailerUserTester) {
        calculatedOrderStub.stubEmptyCalculatedOrder(
            retailerToken = retailerUser.retailerToken,
            checkoutSummary = calculatedOrderStub.checkoutSummaryResult(
                orderSignature = ORDER_SIGNATURE,
                isCheckoutBlocked = true,
                lightweightShippingDisclaimerType = null,
            ),
        )
    }
}
