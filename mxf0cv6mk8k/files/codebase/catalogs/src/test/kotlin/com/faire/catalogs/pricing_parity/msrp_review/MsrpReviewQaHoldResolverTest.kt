package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewBrandMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoMatchReason
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.service.ProductUniverseProductOptionPriceResolutionHelper
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewOutputResolver
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewQaHoldResolver
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewQaHoldResolver.Decision
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewQaHoldResolver.OptionPricing
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewQaHoldResolver.RetailPriceLookup
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewQaHoldResolver.ReviewedItem
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewQaHoldResolverTest {
    private val resolver = MsrpReviewQaHoldResolver(
        outputResolver = MsrpReviewOutputResolver(resolutionHelper = ProductUniverseProductOptionPriceResolutionHelper()),
    )

    private val itemToken = Token.generate<MSRP_REVIEW_ITEM>()
    private val optionToken = Token.generate<PRODUCT_OPTION>()
    private val otherOptionToken = Token.generate<PRODUCT_OPTION>()
    private val referenceMsrp = FaireMoney(amountCents = 1_000L, currency = "USD")
    private val noRetailPrices = RetailPriceLookup.Available(mapOf())

    @Test
    fun `held when Brand Match is not confirmed and the decision resolves to a correction, not just a match`() {
        // observed=2000 vs reference=1000 with a retail price of 3001 resolves to
        // InvalidateAndInsertCorrected, not MarkPending — proving the enforcement predicate is
        // "resolveAction != MarkInvalid", not "resolveAction == MarkPending".
        val item = notConfirmedItem(observedPrice = FaireMoney(amountCents = 2_000L, currency = "USD"))
        val retailPriceLookup = RetailPriceLookup.Available(mapOf(optionToken to FaireMoney(amountCents = 3_001L, currency = "USD")))

        val decision = resolver.resolve(
            item = item,
            isAmazonSourced = true,
            options = listOf(OptionPricing(optionToken, referenceMsrp)),
            retailPriceLookup = retailPriceLookup,
        )

        assertThat(decision).isEqualTo(Decision.Hold)
    }

    @Test
    fun `held when Brand Match is not confirmed and the observed price matches the reference exactly`() {
        val item = notConfirmedItem(observedPrice = referenceMsrp)

        val decision = resolver.resolve(
            item = item,
            isAmazonSourced = true,
            options = listOf(OptionPricing(optionToken, referenceMsrp)),
            retailPriceLookup = noRetailPrices,
        )

        assertThat(decision).isEqualTo(Decision.Hold)
    }

    @Test
    fun `not held when the decision resolves to MarkInvalid`() {
        val item = notConfirmedItem(noMatchReason = MsrpReviewNoMatchReason.SKU)

        val decision = resolver.resolve(
            item = item,
            isAmazonSourced = true,
            options = listOf(OptionPricing(optionToken, referenceMsrp)),
            retailPriceLookup = noRetailPrices,
        )

        assertThat(decision).isNotEqualTo(Decision.Hold)
    }

    @Test
    fun `cleared when every option's decision resolves to MarkInvalid`() {
        val item = notConfirmedItem(noMatchReason = MsrpReviewNoMatchReason.SKU)

        val decision = resolver.resolve(
            item = item,
            isAmazonSourced = true,
            options = listOf(OptionPricing(optionToken, referenceMsrp)),
            retailPriceLookup = noRetailPrices,
        )

        assertThat(decision).isEqualTo(Decision.Clear)
    }

    @Test
    fun `cleared when Brand Match is confirmed even though the decision would otherwise reach enforcement`() {
        val item = confirmedItem(observedPrice = referenceMsrp)

        val decision = resolver.resolve(
            item = item,
            isAmazonSourced = true,
            options = listOf(OptionPricing(optionToken, referenceMsrp)),
            retailPriceLookup = noRetailPrices,
        )

        assertThat(decision).isEqualTo(Decision.Clear)
    }

    @Test
    fun `cleared when Brand Match is confirmed even though the retail-price lookup is unavailable`() {
        // A previously held item whose reviewer now confirms Brand Match must still be cleared even
        // if the batch's retail-price lookup failed — the confirmed-clear path never depends on it.
        val item = confirmedItem(observedPrice = referenceMsrp)

        val decision = resolver.resolve(
            item = item,
            isAmazonSourced = true,
            options = listOf(OptionPricing(optionToken, referenceMsrp)),
            retailPriceLookup = RetailPriceLookup.Unavailable,
        )

        assertThat(decision).isEqualTo(Decision.Clear)
    }

    @Test
    fun `escalated item is never held nor cleared even with an otherwise-holdable decision`() {
        val item = notConfirmedItem(observedPrice = referenceMsrp, isEscalated = true)

        val decision = resolver.resolve(
            item = item,
            isAmazonSourced = true,
            options = listOf(OptionPricing(optionToken, referenceMsrp)),
            retailPriceLookup = noRetailPrices,
        )

        assertThat(decision).isEqualTo(Decision.NoChange)
    }

    @Test
    fun `non-Amazon-sourced item is never held nor cleared even with an otherwise-holdable decision`() {
        val item = notConfirmedItem(observedPrice = referenceMsrp)

        val decision = resolver.resolve(
            item = item,
            isAmazonSourced = false,
            options = listOf(OptionPricing(optionToken, referenceMsrp)),
            retailPriceLookup = noRetailPrices,
        )

        assertThat(decision).isEqualTo(Decision.NoChange)
    }

    @Test
    fun `a resolveAction throw holds rather than clearing or passing through, and does not fail resolution`() {
        // Currency mismatch between the observed price and the retail price makes resolveAction
        // throw IllegalArgumentException. Uncertainty must hold, not pass through, so a transient
        // data problem can never silently let an item skip the second review.
        val item = notConfirmedItem(observedPrice = FaireMoney(amountCents = 2_000L, currency = "USD"))
        val retailPriceLookup = RetailPriceLookup.Available(mapOf(optionToken to FaireMoney(amountCents = 2_000L, currency = "EUR")))

        val decision = resolver.resolve(
            item = item,
            isAmazonSourced = true,
            options = listOf(OptionPricing(optionToken, referenceMsrp)),
            retailPriceLookup = retailPriceLookup,
        )

        assertThat(decision).isEqualTo(Decision.Hold)
    }

    @Test
    fun `held when the retail-price lookup is unavailable`() {
        val item = notConfirmedItem(observedPrice = referenceMsrp)

        val decision = resolver.resolve(
            item = item,
            isAmazonSourced = true,
            options = listOf(OptionPricing(optionToken, referenceMsrp)),
            retailPriceLookup = RetailPriceLookup.Unavailable,
        )

        assertThat(decision).isEqualTo(Decision.Hold)
    }

    @Test
    fun `a could-not-evaluate option never suppresses a real hold from another option`() {
        val item = notConfirmedItem(observedPrice = referenceMsrp)
        val options = listOf(
            OptionPricing(optionToken, referenceMsrp),
            OptionPricing(otherOptionToken, referenceMsrp = null),
        )

        val decision = resolver.resolve(
            item = item,
            isAmazonSourced = true,
            options = options,
            retailPriceLookup = noRetailPrices,
        )

        assertThat(decision).isEqualTo(Decision.Hold)
    }

    @Test
    fun `held, not cleared, when one option is not bound and another could not be evaluated`() {
        // Uncertainty must win over a definitive NOT_BOUND on another option — clearing here would
        // let a real hold slip through on an item this feature exists to catch.
        val item = notConfirmedItem(noMatchReason = MsrpReviewNoMatchReason.SKU)
        val options = listOf(
            // Definitively not bound (MarkInvalid).
            OptionPricing(optionToken, referenceMsrp),
            // Missing its reference price, so it cannot be evaluated.
            OptionPricing(otherOptionToken, referenceMsrp = null),
        )

        val decision = resolver.resolve(
            item = item,
            isAmazonSourced = true,
            options = options,
            retailPriceLookup = noRetailPrices,
        )

        assertThat(decision).isEqualTo(Decision.Hold)
    }

    @Test
    fun `held when Brand Match is not confirmed and every option could not be evaluated`() {
        val item = notConfirmedItem(noMatchReason = MsrpReviewNoMatchReason.SKU)
        val options = listOf(OptionPricing(optionToken, referenceMsrp = null))

        val decision = resolver.resolve(
            item = item,
            isAmazonSourced = true,
            options = options,
            retailPriceLookup = noRetailPrices,
        )

        assertThat(decision).isEqualTo(Decision.Hold)
    }

    @Test
    fun `cleared when every option is definitively not bound, even though the resolver treats uncertainty as a hold`() {
        val item = notConfirmedItem(noMatchReason = MsrpReviewNoMatchReason.SKU)
        val options = listOf(
            OptionPricing(optionToken, referenceMsrp),
            OptionPricing(otherOptionToken, referenceMsrp),
        )

        val decision = resolver.resolve(
            item = item,
            isAmazonSourced = true,
            options = options,
            retailPriceLookup = noRetailPrices,
        )

        assertThat(decision).isEqualTo(Decision.Clear)
    }

    @Test
    fun `never held when Brand Match is unanswered, regardless of any option's enforcement state`() {
        // Uncertainty must not manufacture a hold on an item nobody has answered yet — neither a
        // could-not-evaluate option nor one that would otherwise reach enforcement can hold it.
        val item = notConfirmedItem(observedPrice = referenceMsrp).copy(brandMatchConfirmed = null)
        val options = listOf(
            OptionPricing(optionToken, referenceMsrp), // Would resolve to enforced.
            OptionPricing(otherOptionToken, referenceMsrp = null), // Could not be evaluated.
        )

        val decision = resolver.resolve(
            item = item,
            isAmazonSourced = true,
            options = options,
            retailPriceLookup = noRetailPrices,
        )

        assertThat(decision).isEqualTo(Decision.NoChange)
    }

    private fun notConfirmedItem(
        observedPrice: FaireMoney? = null,
        noMatchReason: MsrpReviewNoMatchReason? = null,
        isEscalated: Boolean = false,
    ): ReviewedItem = ReviewedItem(
        token = itemToken,
        isEscalated = isEscalated,
        brandMatchConfirmed = false,
        brandMatchReason = MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_THIRD_PARTY,
        noMatchReason = noMatchReason,
        noPriceReason = null,
        observedPrice = observedPrice,
        observedCaseSize = if (observedPrice != null) 1L else null,
        initialReviewBypassStatus = null,
    )

    private fun confirmedItem(observedPrice: FaireMoney? = null): ReviewedItem = ReviewedItem(
        token = itemToken,
        isEscalated = false,
        brandMatchConfirmed = true,
        brandMatchReason = null,
        noMatchReason = null,
        noPriceReason = null,
        observedPrice = observedPrice,
        observedCaseSize = if (observedPrice != null) 1L else null,
        initialReviewBypassStatus = null,
    )
}
