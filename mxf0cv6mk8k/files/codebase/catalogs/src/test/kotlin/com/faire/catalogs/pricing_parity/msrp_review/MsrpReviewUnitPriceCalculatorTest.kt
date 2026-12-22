package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewUnitPriceCalculator.toUnitPrice
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewUnitPriceCalculatorTest {
    @Test
    fun `null price returns null regardless of case size`() {
        assertThat(toUnitPrice(price = null, caseSize = 3L)).isNull()
    }

    @Test
    fun `case size dividing evenly returns the exact unit price`() {
        val price = FaireMoney(amountCents = 3000L, currency = "USD")

        assertThat(toUnitPrice(price, caseSize = 3L)).isEqualTo(FaireMoney(amountCents = 1000L, currency = "USD"))
    }

    @Test
    fun `case size that does not divide evenly rounds up to the nearest cent`() {
        val price = FaireMoney(amountCents = 1000L, currency = "USD")

        assertThat(toUnitPrice(price, caseSize = 3L)).isEqualTo(FaireMoney(amountCents = 334L, currency = "USD"))
    }

    @Test
    fun `case size of 1 returns the price unchanged`() {
        val price = FaireMoney(amountCents = 1000L, currency = "USD")

        assertThat(toUnitPrice(price, caseSize = 1L)).isEqualTo(price)
    }

    @Test
    fun `null case size returns the price unchanged`() {
        val price = FaireMoney(amountCents = 1000L, currency = "USD")

        assertThat(toUnitPrice(price, caseSize = null)).isEqualTo(price)
    }

    @Test
    fun `case size of zero returns the price unchanged`() {
        val price = FaireMoney(amountCents = 1000L, currency = "USD")

        assertThat(toUnitPrice(price, caseSize = 0L)).isEqualTo(price)
    }

    @Test
    fun `negative case size returns the price unchanged`() {
        val price = FaireMoney(amountCents = 1000L, currency = "USD")

        assertThat(toUnitPrice(price, caseSize = -1L)).isEqualTo(price)
    }

    @Test
    fun `currency is preserved when dividing`() {
        val price = FaireMoney(amountCents = 3000L, currency = "EUR")

        val unitPrice = toUnitPrice(price, caseSize = 3L)

        assertThat(unitPrice?.currency).isEqualTo("EUR")
    }

    @Test
    fun `price with null amountCents and a multi-unit case size passes through unchanged`() {
        val price = FaireMoney(amountCents = null, currency = "USD")

        assertThat(toUnitPrice(price, caseSize = 3L)).isEqualTo(price)
    }
}
