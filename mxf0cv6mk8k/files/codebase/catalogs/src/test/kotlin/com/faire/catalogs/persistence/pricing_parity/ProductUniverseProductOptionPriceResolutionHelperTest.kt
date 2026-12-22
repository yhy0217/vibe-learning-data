package com.faire.catalogs.persistence.pricing_parity

import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.UNDERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.service.ProductUniverseProductOptionPriceResolutionHelper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
internal class ProductUniverseProductOptionPriceResolutionHelperTest {

    private val helper = ProductUniverseProductOptionPriceResolutionHelper()

    @Test
    fun `overpriced - exact match is resolved`() {
        assertThat(helper.isResolved(retailPriceCents = 1000L, referenceMsrpCents = 1000L, issueType = OVERPRICED))
            .isTrue()
    }

    @Test
    fun `overpriced - retail exactly 5 percent above reference is resolved`() {
        assertThat(helper.isResolved(retailPriceCents = 10500L, referenceMsrpCents = 10000L, issueType = OVERPRICED))
            .isTrue()
    }

    @Test
    fun `overpriced - retail just over 5 percent above reference is not resolved`() {
        assertThat(helper.isResolved(retailPriceCents = 10501L, referenceMsrpCents = 10000L, issueType = OVERPRICED))
            .isFalse()
    }

    @Test
    fun `overpriced - retail far below reference is resolved`() {
        assertThat(helper.isResolved(retailPriceCents = 9499L, referenceMsrpCents = 10000L, issueType = OVERPRICED))
            .isTrue()
    }

    @Test
    fun `overpriced - retail far above reference is not resolved`() {
        assertThat(helper.isResolved(retailPriceCents = 1_060_000L, referenceMsrpCents = 1_000_000L, issueType = OVERPRICED))
            .isFalse()
    }

    @Test
    fun `underpriced - exact match is resolved`() {
        assertThat(helper.isResolved(retailPriceCents = 1000L, referenceMsrpCents = 1000L, issueType = UNDERPRICED))
            .isTrue()
    }

    @Test
    fun `underpriced - retail exactly 5 percent below reference is resolved`() {
        assertThat(helper.isResolved(retailPriceCents = 9500L, referenceMsrpCents = 10000L, issueType = UNDERPRICED))
            .isTrue()
    }

    @Test
    fun `underpriced - retail just over 5 percent below reference is not resolved`() {
        assertThat(helper.isResolved(retailPriceCents = 9499L, referenceMsrpCents = 10000L, issueType = UNDERPRICED))
            .isFalse()
    }

    @Test
    fun `underpriced - retail exactly 5 percent above reference is resolved`() {
        assertThat(helper.isResolved(retailPriceCents = 10500L, referenceMsrpCents = 10000L, issueType = UNDERPRICED))
            .isTrue()
    }

    @Test
    fun `underpriced - retail just over 5 percent above reference is not resolved`() {
        assertThat(helper.isResolved(retailPriceCents = 10501L, referenceMsrpCents = 10000L, issueType = UNDERPRICED))
            .isFalse()
    }

    @Test
    fun `underpriced - retail far above reference is not resolved`() {
        assertThat(helper.isResolved(retailPriceCents = 1_060_000L, referenceMsrpCents = 1_000_000L, issueType = UNDERPRICED))
            .isFalse()
    }

    @Test
    fun `underpriced - retail far below reference is not resolved`() {
        assertThat(helper.isResolved(retailPriceCents = 940_000L, referenceMsrpCents = 1_000_000L, issueType = UNDERPRICED))
            .isFalse()
    }

    @Test
    fun `overpriced - both prices zero is resolved`() {
        assertThat(helper.isResolved(retailPriceCents = 0L, referenceMsrpCents = 0L, issueType = OVERPRICED))
            .isTrue()
    }

    @Test
    fun `underpriced - both prices zero is resolved`() {
        assertThat(helper.isResolved(retailPriceCents = 0L, referenceMsrpCents = 0L, issueType = UNDERPRICED))
            .isTrue()
    }

    @Test
    fun `overpriced - reference zero and retail non-zero is not resolved`() {
        assertThat(helper.isResolved(retailPriceCents = 1L, referenceMsrpCents = 0L, issueType = OVERPRICED))
            .isFalse()
    }

    @Test
    fun `underpriced - reference zero and retail non-zero is not resolved`() {
        assertThat(helper.isResolved(retailPriceCents = 1L, referenceMsrpCents = 0L, issueType = UNDERPRICED))
            .isFalse()
    }

    @Test
    fun `money - retail within tolerance in the same currency is resolved`() {
        assertThat(
            helper.isResolved(
                retailPrice = FaireMoney(amountCents = 10500L, currency = "USD"),
                referenceMsrp = FaireMoney(amountCents = 10000L, currency = "USD"),
                issueType = OVERPRICED,
            ),
        ).isTrue()
    }

    @Test
    fun `money - retail outside tolerance in the same currency is not resolved`() {
        assertThat(
            helper.isResolved(
                retailPrice = FaireMoney(amountCents = 10501L, currency = "USD"),
                referenceMsrp = FaireMoney(amountCents = 10000L, currency = "USD"),
                issueType = OVERPRICED,
            ),
        ).isFalse()
    }

    @Test
    fun `money - underpriced issue type is respected`() {
        assertThat(
            helper.isResolved(
                retailPrice = FaireMoney(amountCents = 9499L, currency = "USD"),
                referenceMsrp = FaireMoney(amountCents = 10000L, currency = "USD"),
                issueType = UNDERPRICED,
            ),
        ).isFalse()
    }

    @Test
    fun `money - matching amount in a different currency is not resolved`() {
        assertThat(
            helper.isResolved(
                retailPrice = FaireMoney(amountCents = 10000L, currency = "EUR"),
                referenceMsrp = FaireMoney(amountCents = 10000L, currency = "USD"),
                issueType = OVERPRICED,
            ),
        ).isFalse()
    }

    @Test
    fun `money - missing retail price is resolved`() {
        assertThat(
            helper.isResolved(
                retailPrice = null,
                referenceMsrp = FaireMoney(amountCents = 10000L, currency = "USD"),
                issueType = OVERPRICED,
            ),
        ).isTrue()
    }

    @Test
    fun `money - retail price without an amount is resolved`() {
        assertThat(
            helper.isResolved(
                retailPrice = FaireMoney(amountCents = null, currency = "USD"),
                referenceMsrp = FaireMoney(amountCents = 10000L, currency = "USD"),
                issueType = OVERPRICED,
            ),
        ).isTrue()
    }

    @Test
    fun `money - reference msrp without an amount is resolved`() {
        assertThat(
            helper.isResolved(
                retailPrice = FaireMoney(amountCents = 10000L, currency = "USD"),
                referenceMsrp = FaireMoney(amountCents = null, currency = "USD"),
                issueType = OVERPRICED,
            ),
        ).isTrue()
    }
}
