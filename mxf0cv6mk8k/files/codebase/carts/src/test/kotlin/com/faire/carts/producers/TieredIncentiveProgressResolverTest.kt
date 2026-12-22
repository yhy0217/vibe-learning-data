package com.faire.carts.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.carts.FirstOrderIncentiveData
import com.faire.proto.carts.InternalCartSummaryResponse
import com.faire.proto.data.BrandDiscount
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class TieredIncentiveProgressResolverTest {
    private fun cartSummary(
        brandTokens: List<String> = listOf("b1", "b2"),
        excludedBrandTokens: List<String> = listOf(),
        discountType: BrandDiscount.Type? = BrandDiscount.Type.TIERED_FOI_DISCOUNT,
        gatedCapCents: Long? = GATED_CAP_CENTS,
        minEligibleBrandCount: Int? = MIN_ELIGIBLE_BRAND_COUNT,
    ) = InternalCartSummaryResponse(
        brandTokensReadyToCheckout = brandTokens,
        firstOrderIncentiveData = FirstOrderIncentiveData(
            discountType = discountType,
            excludedBrandTokens = excludedBrandTokens,
            baseCap = moneyOf(BASE_CAP_CENTS, USD),
            gatedCap = gatedCapCents?.let { moneyOf(it, USD) },
            minEligibleBrandCount = minEligibleBrandCount,
        ),
    )

    @Test
    fun `reports the brands still needed and the tier amounts`() {
        assertThat(TieredIncentiveProgressResolver.resolve(cartSummary(brandTokens = listOf("b1")))).isEqualTo(
            TieredIncentiveProgress(
                remainingBrandCount = 2,
                maxAmount = moneyOf(GATED_CAP_CENTS, USD),
                additionalAmount = moneyOf(GATED_CAP_CENTS - BASE_CAP_CENTS, USD),
            ),
        )
    }

    @Test
    fun `reports no remaining brands once the minimum is reached`() {
        val progress = TieredIncentiveProgressResolver.resolve(cartSummary(brandTokens = listOf("b1", "b2", "b3", "b4")))

        assertThat(progress?.remainingBrandCount).isEqualTo(0)
    }

    @Test
    fun `reports progress for the auto extend and last chance discounts`() {
        listOf(
            BrandDiscount.Type.TIERED_FOI_AUTO_EXTEND_DISCOUNT,
            BrandDiscount.Type.TIERED_FOI_LAST_CHANCE_DISCOUNT,
        ).forEach { discountType ->
            assertThat(TieredIncentiveProgressResolver.resolve(cartSummary(discountType = discountType))?.remainingBrandCount).isEqualTo(1)
        }
    }

    @Test
    fun `does not count brands excluded by the offer`() {
        val progress = TieredIncentiveProgressResolver.resolve(
            cartSummary(brandTokens = listOf("b1", "b2", "b3"), excludedBrandTokens = listOf("b1")),
        )

        assertThat(progress?.remainingBrandCount).isEqualTo(1)
    }

    @Test
    fun `returns nothing for a non tiered or absent discount`() {
        assertThat(
            TieredIncentiveProgressResolver.resolve(
                cartSummary(discountType = BrandDiscount.Type.FIRST_ORDER_INCENTIVE_V2_50_PERCENT_OFF_DISCOUNT),
            ),
        )
            .isNull()
        assertThat(TieredIncentiveProgressResolver.resolve(cartSummary(discountType = null))).isNull()
        assertThat(TieredIncentiveProgressResolver.resolve(InternalCartSummaryResponse(brandTokensReadyToCheckout = listOf("b1")))).isNull()
    }

    @Test
    fun `returns nothing when a cap or the minimum brand count is missing`() {
        assertThat(TieredIncentiveProgressResolver.resolve(cartSummary(gatedCapCents = null))).isNull()
        assertThat(TieredIncentiveProgressResolver.resolve(cartSummary(minEligibleBrandCount = null))).isNull()
    }

    @Test
    fun `returns nothing when the gated cap does not exceed the base cap`() {
        assertThat(TieredIncentiveProgressResolver.resolve(cartSummary(gatedCapCents = BASE_CAP_CENTS))).isNull()
    }
}

private const val BASE_CAP_CENTS = 100_00L
private const val GATED_CAP_CENTS = 150_00L
private const val MIN_ELIGIBLE_BRAND_COUNT = 3
