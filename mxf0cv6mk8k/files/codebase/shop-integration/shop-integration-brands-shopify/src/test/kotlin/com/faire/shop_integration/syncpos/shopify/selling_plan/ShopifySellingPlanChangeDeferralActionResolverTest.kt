package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanChangeDeferralActionResolver.DeferralAction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.random.Random

@TagProductArea(ProductArea.PREORDERS)
internal class ShopifySellingPlanChangeDeferralActionResolverTest {
    @Test
    fun `a pull under the deferral limit is deferred 30 to 60 seconds with its count raised by one`() {
        val deferralActions = (0 until 50).map { seed ->
            ShopifySellingPlanChangeDeferralActionResolver.resolve(deferralCount = 9, random = Random(seed))
        }

        assertThat(deferralActions).allSatisfy { deferralAction ->
            assertThat(deferralAction).isInstanceOf(DeferralAction.Defer::class.java)
            with(deferralAction as DeferralAction.Defer) {
                assertThat(nextDeferralCount).isEqualTo(10)
                assertThat(delay).isBetween(Duration.ofSeconds(30), Duration.ofSeconds(60))
            }
        }
    }

    @Test
    fun `a pull at the deferral limit gives up`() {
        assertThat(ShopifySellingPlanChangeDeferralActionResolver.resolve(deferralCount = 10)).isEqualTo(DeferralAction.GiveUp)
    }
}
