package com.faire.promocodes

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.events.OrderPromoCodeEvent
import com.faire.proto.data.Order.State.CANCELED
import com.faire.proto.data.Order.State.PROCESSING
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsPromoCodeUsageCheckerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var checker: CartsPromoCodeUsageChecker

    @Test
    fun `retailer with no order_promo_codes rows has not used the code`() {
        val retailerToken = Token.generate<RETAILER>()

        assertThat(checker.hasUsedPromoCode(retailerToken, "NEVERUSED")).isFalse()
    }

    @Test
    fun `retailer with a processing order that used the code has used it`() {
        val retailerToken = Token.generate<RETAILER>()
        val orderToken = testSetupHelper.createOrderSnapshot(retailerToken = retailerToken, state = PROCESSING).token
        testSetupHelper.publish(OrderPromoCodeEvent(orderToken = orderToken, code = "REGULAR10", retailerToken = retailerToken))

        assertThat(checker.hasUsedPromoCode(retailerToken, "REGULAR10")).isTrue()
    }

    @Test
    fun `a canceled order releases a non-strict single-use code`() {
        val retailerToken = Token.generate<RETAILER>()
        val orderToken = testSetupHelper.createOrderSnapshot(retailerToken = retailerToken, state = CANCELED).token
        testSetupHelper.publish(OrderPromoCodeEvent(orderToken = orderToken, code = "REGULAR10", retailerToken = retailerToken))

        assertThat(checker.hasUsedPromoCode(retailerToken, "REGULAR10")).isFalse()
    }

    @Test
    fun `a canceled order still consumes a strict single-use code`() {
        val retailerToken = Token.generate<RETAILER>()
        val orderToken = testSetupHelper.createOrderSnapshot(retailerToken = retailerToken, state = CANCELED).token
        testSetupHelper.publish(
            OrderPromoCodeEvent(orderToken = orderToken, code = PromoCodeType.MARA100.name, retailerToken = retailerToken),
        )

        assertThat(checker.hasUsedPromoCode(retailerToken, PromoCodeType.MARA100.name)).isTrue()
    }

    @Test
    fun `usage by a different retailer does not count`() {
        val retailerToken = Token.generate<RETAILER>()
        val otherRetailerToken = Token.generate<RETAILER>()
        val orderToken = testSetupHelper.createOrderSnapshot(retailerToken = otherRetailerToken, state = PROCESSING).token
        testSetupHelper.publish(
            OrderPromoCodeEvent(orderToken = orderToken, code = "REGULAR10", retailerToken = otherRetailerToken),
        )

        assertThat(checker.hasUsedPromoCode(retailerToken, "REGULAR10")).isFalse()
    }
}
