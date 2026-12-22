package com.faire.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.orders.events.NextOrderReturnEligibility
import com.faire.test.DisableInjectorCache
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
@DisableInjectorCache
internal class LayoutBrandPageNextOrderReturnEligibilityCheckerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var checker: LayoutBrandPageNextOrderReturnEligibilityChecker

    @Inject
    private lateinit var eventBus: TestEventBus

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `returns false when there is no eligibility record`() {
        assertThat(checker.hasNextOrderEligibility(retailerToken, brandToken)).isFalse()
    }

    @Test
    fun `returns true when the eligibility record is active`() {
        publish(retailerToken, brandToken, NextOrderReturnEligibility.State.ACTIVE)

        assertThat(checker.hasNextOrderEligibility(retailerToken, brandToken)).isTrue()
    }

    @Test
    fun `returns false once the eligibility record has been claimed`() {
        publish(retailerToken, brandToken, NextOrderReturnEligibility.State.ACTIVE, version = 1)
        publish(retailerToken, brandToken, NextOrderReturnEligibility.State.CLAIMED, version = 2)

        assertThat(checker.hasNextOrderEligibility(retailerToken, brandToken)).isFalse()
    }

    @Test
    fun `does not use an active record of the same retailer for a different brand`() {
        publish(retailerToken, Token.generate<BRAND>(), NextOrderReturnEligibility.State.ACTIVE)

        assertThat(checker.hasNextOrderEligibility(retailerToken, brandToken)).isFalse()
    }

    @Test
    fun `does not use an active record of the same brand for a different retailer`() {
        publish(Token.generate<RETAILER>(), brandToken, NextOrderReturnEligibility.State.ACTIVE)

        assertThat(checker.hasNextOrderEligibility(retailerToken, brandToken)).isFalse()
    }

    private fun publish(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        state: NextOrderReturnEligibility.State,
        version: Long = 1,
    ) {
        eventBus.simulatePublish(
            NextOrderReturnEligibility(
                version = version,
                retailerToken = retailerToken,
                brandToken = brandToken,
                state = state,
            ),
        )
    }
}
