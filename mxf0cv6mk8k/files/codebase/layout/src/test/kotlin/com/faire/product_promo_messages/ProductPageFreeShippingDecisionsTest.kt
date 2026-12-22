package com.faire.product_promo_messages

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.FaireMoney
import com.faire.shipments.cost_prediction.BrandLowestTierFreeShippingPromoFetcher
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class ProductPageFreeShippingDecisionsTest {
    private val brandLowestTierFreeShippingPromoFetcher = mockk<BrandLowestTierFreeShippingPromoFetcher>()
    private val decisions = ProductPageFreeShippingDecisions(
        freeShippingService = mockk(),
        settings = mockk(),
        brandLowestTierFreeShippingPromoFetcher = brandLowestTierFreeShippingPromoFetcher,
    )

    @Test
    fun `hides the guaranteed threshold when a brand promo offers free shipping below it`() {
        val guaranteedThreshold = usd(300_00L)
        val brandPromoMinimums = listOf(usd(150_00L))
        givenBrandPromoFreeShippingIsLower(
            isLower = true,
            freeShippingMinimums = brandPromoMinimums,
            brandGuaranteedFreeShippingThresholdAmount = guaranteedThreshold,
        )

        assertThat(
            decisions.guaranteedFreeShippingThresholdToShow(
                guaranteedFreeShippingThreshold = guaranteedThreshold,
                brandPromoFreeShippingMinimums = brandPromoMinimums,
            ),
        ).isNull()
    }

    @Test
    fun `shows the guaranteed threshold when no brand promo offers free shipping below it`() {
        val guaranteedThreshold = usd(300_00L)
        val brandPromoMinimums = listOf(usd(500_00L))
        givenBrandPromoFreeShippingIsLower(
            isLower = false,
            freeShippingMinimums = brandPromoMinimums,
            brandGuaranteedFreeShippingThresholdAmount = guaranteedThreshold,
        )

        assertThat(
            decisions.guaranteedFreeShippingThresholdToShow(
                guaranteedFreeShippingThreshold = guaranteedThreshold,
                brandPromoFreeShippingMinimums = brandPromoMinimums,
            ),
        ).isEqualTo(guaranteedThreshold)
    }

    @Test
    fun `shows no guaranteed threshold when the brand has none`() {
        assertThat(
            decisions.guaranteedFreeShippingThresholdToShow(
                guaranteedFreeShippingThreshold = null,
                brandPromoFreeShippingMinimums = listOf(usd(150_00L)),
            ),
        ).isNull()
    }

    @Test
    fun `picks the lowest minimum among free-shipping promos`() {
        val promos = listOf(
            freeShippingPromo(minimumCents = 300_00L),
            freeShippingPromo(minimumCents = 250_00L),
            freeShippingPromo(minimumCents = 100_00L).copy(freeShipping = false),
        )

        assertThat(decisions.freeShippingMinimum(promos)).isEqualTo(usd(250_00L))
    }

    @Test
    fun `skips a free-shipping promo without a minimum amount`() {
        val promos = listOf(
            freeShippingPromo(minimumCents = 300_00L),
            freeShippingPromo(minimumCents = 250_00L).copy(minimumAmount = null),
        )

        assertThat(decisions.freeShippingMinimum(promos)).isEqualTo(usd(300_00L))
    }

    @Test
    fun `skips a free-shipping promo whose minimum amount has no cents`() {
        val promos = listOf(
            freeShippingPromo(minimumCents = 300_00L),
            freeShippingPromo(minimumCents = 250_00L).copy(minimumAmount = FaireMoney(currency = "USD")),
        )

        assertThat(decisions.freeShippingMinimum(promos)).isEqualTo(usd(300_00L))
    }

    @Test
    fun `does not need minimum cents`() {
        val promos = listOf(freeShippingPromo(minimumCents = 250_00L).copy(minimumCents = null))

        assertThat(decisions.freeShippingMinimum(promos)).isEqualTo(usd(250_00L))
    }

    @Test
    fun `returns no minimum without a free-shipping promo`() {
        assertThat(decisions.freeShippingMinimum(listOf(freeShippingPromo(250_00L).copy(freeShipping = false)))).isNull()
    }

    private fun givenBrandPromoFreeShippingIsLower(
        isLower: Boolean,
        freeShippingMinimums: List<FaireMoney>,
        brandGuaranteedFreeShippingThresholdAmount: FaireMoney?,
    ) {
        every {
            brandLowestTierFreeShippingPromoFetcher.hasLowerBrandPromoDetailsFreeShippingThanFreeShippingThreshold(
                freeShippingMinimums = freeShippingMinimums,
                brandGuaranteedFreeShippingThresholdAmount = brandGuaranteedFreeShippingThresholdAmount,
            )
        } returns isLower
    }

    private fun freeShippingPromo(minimumCents: Long): BrandPromo {
        return BrandPromo(freeShipping = true, minimumCents = minimumCents, minimumAmount = usd(minimumCents))
    }

    private fun usd(amountCents: Long): FaireMoney = FaireMoney(amountCents = amountCents, currency = "USD")
}
