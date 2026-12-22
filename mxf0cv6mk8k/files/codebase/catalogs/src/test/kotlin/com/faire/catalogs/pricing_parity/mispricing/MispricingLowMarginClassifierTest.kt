package com.faire.catalogs.pricing_parity.mispricing

import com.faire.catalogs.pricing_parity.mispricing.service.MispricingLowMarginClassifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MispricingLowMarginClassifierTest {
    @Test
    fun `uses 35 percent for food and beverage brands and 50 percent otherwise`() {
        assertThat(MispricingLowMarginClassifier.thresholdPercent(isFoodAndBeverage = true)).isEqualTo(35)
        assertThat(MispricingLowMarginClassifier.thresholdPercent(isFoodAndBeverage = false)).isEqualTo(50)
    }

    @Test
    fun `a margin of exactly 50 percent is not low at the generic threshold`() {
        assertThat(isLowMargin(retailPriceCents = 10_00L, wholesalePriceCents = 5_00L, thresholdPercent = 50)).isFalse()
        assertThat(isLowMargin(retailPriceCents = 10_00L, wholesalePriceCents = 5_06L, thresholdPercent = 50)).isTrue()
    }

    @Test
    fun `a margin of exactly 35 percent is not low at the food and beverage threshold`() {
        assertThat(isLowMargin(retailPriceCents = 10_00L, wholesalePriceCents = 6_50L, thresholdPercent = 35)).isFalse()
        assertThat(isLowMargin(retailPriceCents = 10_00L, wholesalePriceCents = 6_56L, thresholdPercent = 35)).isTrue()
    }

    @Test
    fun `rounds the margin half-even to 2 decimals before comparing`() {
        assertThat(isLowMargin(retailPriceCents = 1000_00L, wholesalePriceCents = 500_40L, thresholdPercent = 50))
            .isFalse()
        assertThat(isLowMargin(retailPriceCents = 1000_00L, wholesalePriceCents = 505_00L, thresholdPercent = 50))
            .isFalse()
        assertThat(isLowMargin(retailPriceCents = 1000_00L, wholesalePriceCents = 515_00L, thresholdPercent = 50))
            .isTrue()
        assertThat(isLowMargin(retailPriceCents = 1000_00L, wholesalePriceCents = 655_00L, thresholdPercent = 35))
            .isTrue()
    }

    @Test
    fun `is not low when the margin cannot be computed`() {
        assertThat(isLowMargin(retailPriceCents = null, wholesalePriceCents = 5_00L, thresholdPercent = 50)).isFalse()
        assertThat(isLowMargin(retailPriceCents = 0L, wholesalePriceCents = 5_00L, thresholdPercent = 50)).isFalse()
        assertThat(isLowMargin(retailPriceCents = 10_00L, wholesalePriceCents = null, thresholdPercent = 50)).isFalse()
    }

    private fun isLowMargin(retailPriceCents: Long?, wholesalePriceCents: Long?, thresholdPercent: Int): Boolean =
        MispricingLowMarginClassifier.isLowMargin(
            retailPriceCents = retailPriceCents,
            wholesalePriceCents = wholesalePriceCents,
            thresholdPercent = thresholdPercent,
        )
}
