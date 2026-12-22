package com.faire.pdp.margin_flag

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class GoodMarginFlagCalculatorTest {
    @Test
    fun `flags a margin exactly five points above the median`() {
        val evaluation = GoodMarginFlagCalculator.evaluate(
            msrp = moneyOf(1_000L, "USD"),
            discountedWsp = moneyOf(400L, "USD"),
            peerMedianPct = 0.55,
        )

        with(evaluation!!) {
            assertThat(optionMargin).isEqualByComparingTo(BigDecimal("0.6"))
            assertThat(categoryMedianMargin).isEqualByComparingTo(BigDecimal("0.55"))
        }
    }

    @Test
    fun `does not flag a margin just under five points above the median`() {
        val evaluation = GoodMarginFlagCalculator.evaluate(
            msrp = moneyOf(1_000L, "USD"),
            discountedWsp = moneyOf(401L, "USD"),
            peerMedianPct = 0.55,
        )

        assertThat(evaluation).isNull()
    }

    @Test
    fun `uses the discounted wholesale price`() {
        val evaluation = GoodMarginFlagCalculator.evaluate(
            msrp = moneyOf(1_000L, "USD"),
            discountedWsp = moneyOf(300L, "USD"),
            peerMedianPct = 0.6,
        )

        assertThat(evaluation!!.optionMargin).isEqualByComparingTo(BigDecimal("0.7"))
    }

    @Test
    fun `does not flag without an msrp`() {
        val evaluation = GoodMarginFlagCalculator.evaluate(
            msrp = null,
            discountedWsp = moneyOf(400L, "USD"),
            peerMedianPct = 0.1,
        )

        assertThat(evaluation).isNull()
    }

    @Test
    fun `does not flag a zero msrp`() {
        val evaluation = GoodMarginFlagCalculator.evaluate(
            msrp = moneyOf(0L, "USD"),
            discountedWsp = moneyOf(0L, "USD"),
            peerMedianPct = -1.0,
        )

        assertThat(evaluation).isNull()
    }

    @Test
    fun `does not flag prices in two currencies`() {
        val evaluation = GoodMarginFlagCalculator.evaluate(
            msrp = moneyOf(1_000L, "USD"),
            discountedWsp = moneyOf(400L, "CAD"),
            peerMedianPct = 0.1,
        )

        assertThat(evaluation).isNull()
    }
}
