package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoPriceReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries.ReviewedItemOptionWithPrices
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewReferencePriceMatchChecker.BatchReferencePriceMatchEntry
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewReferencePriceMatchChecker.ReferencePriceMatchResult
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewReferencePriceMatchChecker.batchCompareReviewPricesWithReferencePrices
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewReferencePriceMatchChecker.compareReviewPriceWithReferencePrice
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewReferencePriceMatchCheckerTest {
    private val referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD")
    private val differingMsrp = FaireMoney(amountCents = 1500L, currency = "USD")

    @Test
    fun `noMatchReason set returns NoMatch with REVIEWED_PRICE_NOT_AVAILABLE`() {
        val result = check(
            noMatchReason = MsrpReviewNoMatchReason.SKU,
            noPriceReason = null,
            reviewPrice = null,
        )

        assertThat(result).isEqualTo(ReferencePriceMatchResult.NoMatch(ReferencePriceMatchResult.Reason.REVIEWED_PRICE_NOT_AVAILABLE))
    }

    @Test
    fun `noPriceReason set returns NoMatch with REVIEWED_PRICE_NOT_AVAILABLE`() {
        val result = check(
            noMatchReason = null,
            noPriceReason = MsrpReviewNoPriceReason.PRICE_MISSING_FROM_SOURCE,
            reviewPrice = null,
        )

        assertThat(result).isEqualTo(ReferencePriceMatchResult.NoMatch(ReferencePriceMatchResult.Reason.REVIEWED_PRICE_NOT_AVAILABLE))
    }

    @Test
    fun `no decision and null price returns NoMatch with REVIEW_EMPTY`() {
        val result = check(
            noMatchReason = null,
            noPriceReason = null,
            reviewPrice = null,
        )

        assertThat(result).isEqualTo(ReferencePriceMatchResult.NoMatch(ReferencePriceMatchResult.Reason.REVIEW_EMPTY))
    }

    @Test
    fun `review price equal to reference returns Match`() {
        val result = check(
            noMatchReason = null,
            noPriceReason = null,
            reviewPrice = referenceMsrp,
        )

        assertThat(result).isEqualTo(ReferencePriceMatchResult.Match)
    }

    @Test
    fun `review price differing in amount returns NoMatch with PRICES_DIFFER`() {
        val result = check(
            noMatchReason = null,
            noPriceReason = null,
            reviewPrice = differingMsrp,
        )

        assertThat(result).isEqualTo(ReferencePriceMatchResult.NoMatch(ReferencePriceMatchResult.Reason.PRICES_DIFFER))
    }

    @Test
    fun `review price differing in currency returns NoMatch with PRICES_DIFFER`() {
        val differingCurrency = FaireMoney(amountCents = 1000L, currency = "EUR")

        val result = check(
            noMatchReason = null,
            noPriceReason = null,
            reviewPrice = differingCurrency,
        )

        assertThat(result).isEqualTo(ReferencePriceMatchResult.NoMatch(ReferencePriceMatchResult.Reason.PRICES_DIFFER))
    }

    @Test
    fun `brandMatchConfirmed false returns NoMatch with BRAND_NOT_CONFIRMED even when prices match`() {
        val result = compareReviewPriceWithReferencePrice(
            reviewNoMatchReason = null,
            reviewNoPriceReason = null,
            reviewPrice = referenceMsrp,
            reviewCaseSize = 1L,
            referenceMsrp = referenceMsrp,
            brandMatchConfirmed = false,
        )

        assertThat(result).isEqualTo(ReferencePriceMatchResult.NoMatch(ReferencePriceMatchResult.Reason.BRAND_NOT_CONFIRMED))
    }

    @Test
    fun `no reviewed options returns empty list`() {
        assertThat(batchCompareReviewPricesWithReferencePrices(listOf(), mapOf())).isEmpty()
    }

    @Test
    fun `option matching reference MSRP returns a Match tied to its review item and price tokens`() {
        val reviewItemToken = Token.generate<MSRP_REVIEW_ITEM>()
        val priceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val option = buildOption(reviewItemToken, priceToken, observedPrice = referenceMsrp)

        val verifications = batchCompareReviewPricesWithReferencePrices(
            listOf(option),
            mapOf(priceToken to referenceMsrp),
        )

        assertThat(verifications).containsExactly(
            BatchReferencePriceMatchEntry(
                reviewItemToken = reviewItemToken,
                productUniversePriceToken = priceToken,
                referencePriceMatch = ReferencePriceMatchResult.Match,
            ),
        )
    }

    @Test
    fun `option differing from reference MSRP returns a NoMatch result`() {
        val reviewItemToken = Token.generate<MSRP_REVIEW_ITEM>()
        val priceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val option = buildOption(reviewItemToken, priceToken, observedPrice = differingMsrp)

        val verifications = batchCompareReviewPricesWithReferencePrices(
            listOf(option),
            mapOf(priceToken to referenceMsrp),
        )

        assertThat(verifications).containsExactly(
            BatchReferencePriceMatchEntry(
                reviewItemToken = reviewItemToken,
                productUniversePriceToken = priceToken,
                referencePriceMatch = ReferencePriceMatchResult.NoMatch(
                    ReferencePriceMatchResult.Reason.PRICES_DIFFER,
                ),
            ),
        )
    }

    @Test
    fun `multiple options on the same review item dedupe to a single verification`() {
        val reviewItemToken = Token.generate<MSRP_REVIEW_ITEM>()
        val firstPriceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val secondPriceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val options = listOf(
            buildOption(reviewItemToken, firstPriceToken, observedPrice = referenceMsrp),
            buildOption(reviewItemToken, secondPriceToken, observedPrice = referenceMsrp),
        )

        val verifications = batchCompareReviewPricesWithReferencePrices(
            options,
            mapOf(
                firstPriceToken to referenceMsrp,
                secondPriceToken to referenceMsrp,
            ),
        )

        assertThat(verifications).hasSize(1)
        assertThat(verifications.single().reviewItemToken).isEqualTo(reviewItemToken)
        assertThat(verifications.single().productUniversePriceToken).isEqualTo(firstPriceToken)
    }

    @Test
    fun `option with no matching price row is skipped`() {
        val reviewItemToken = Token.generate<MSRP_REVIEW_ITEM>()
        val priceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val option = buildOption(reviewItemToken, priceToken, observedPrice = referenceMsrp)

        assertThat(batchCompareReviewPricesWithReferencePrices(listOf(option), mapOf())).isEmpty()
    }

    @Test
    fun `option with a no-match reason and no observed price returns a NoMatch result`() {
        val reviewItemToken = Token.generate<MSRP_REVIEW_ITEM>()
        val priceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val option = ReviewedItemOptionWithPrices(
            reviewItemToken = reviewItemToken,
            productUniversePriceToken = priceToken,
            noMatchReason = MsrpReviewNoMatchReason.SKU,
            noPriceReason = null,
            observedPriceMinor = null,
            observedPriceCurrency = null,
            observedCaseSize = null,
            initialReviewCompletedAt = DateTime.parse("2026-06-01T00:00:00Z"),
            qaReviewCompletedAt = null,
            initialReviewBypassStatus = null,
        )

        val verifications = batchCompareReviewPricesWithReferencePrices(
            listOf(option),
            mapOf(priceToken to referenceMsrp),
        )

        assertThat(verifications).containsExactly(
            BatchReferencePriceMatchEntry(
                reviewItemToken = reviewItemToken,
                productUniversePriceToken = priceToken,
                referencePriceMatch = ReferencePriceMatchResult.NoMatch(
                    ReferencePriceMatchResult.Reason.REVIEWED_PRICE_NOT_AVAILABLE,
                ),
            ),
        )
    }

    @Test
    fun `case price that divides evenly to the reference unit price returns Match`() {
        val casePrice = FaireMoney(amountCents = 3000L, currency = "USD")

        val result = check(
            noMatchReason = null,
            noPriceReason = null,
            reviewPrice = casePrice,
            reviewCaseSize = 3L,
        )

        assertThat(result).isEqualTo(ReferencePriceMatchResult.Match)
    }

    @Test
    fun `case price that rounds up to a value differing from the reference returns NoMatch with PRICES_DIFFER`() {
        val casePrice = FaireMoney(amountCents = 1000L, currency = "USD")

        val result = check(
            noMatchReason = null,
            noPriceReason = null,
            reviewPrice = casePrice,
            reviewCaseSize = 3L,
        )

        assertThat(result).isEqualTo(ReferencePriceMatchResult.NoMatch(ReferencePriceMatchResult.Reason.PRICES_DIFFER))
    }

    @Test
    fun `batch comparison divides a multi-unit case price before matching against the reference`() {
        val reviewItemToken = Token.generate<MSRP_REVIEW_ITEM>()
        val priceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val casePrice = FaireMoney(amountCents = 3000L, currency = "USD")
        val option = buildOption(reviewItemToken, priceToken, observedPrice = casePrice, observedCaseSize = 3L)

        val verifications = batchCompareReviewPricesWithReferencePrices(
            listOf(option),
            mapOf(priceToken to referenceMsrp),
        )

        assertThat(verifications).containsExactly(
            BatchReferencePriceMatchEntry(
                reviewItemToken = reviewItemToken,
                productUniversePriceToken = priceToken,
                referencePriceMatch = ReferencePriceMatchResult.Match,
            ),
        )
    }

    private fun check(
        noMatchReason: MsrpReviewNoMatchReason?,
        noPriceReason: MsrpReviewNoPriceReason?,
        reviewPrice: FaireMoney?,
        reviewCaseSize: Long? = 1L,
    ): ReferencePriceMatchResult = compareReviewPriceWithReferencePrice(
        reviewNoMatchReason = noMatchReason,
        reviewNoPriceReason = noPriceReason,
        reviewPrice = reviewPrice,
        reviewCaseSize = reviewCaseSize,
        referenceMsrp = referenceMsrp,
    )

    private fun buildOption(
        reviewItemToken: Token<MSRP_REVIEW_ITEM>,
        priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        observedPrice: FaireMoney,
        observedCaseSize: Long? = 1L,
    ): ReviewedItemOptionWithPrices = ReviewedItemOptionWithPrices(
        reviewItemToken = reviewItemToken,
        productUniversePriceToken = priceToken,
        noMatchReason = null,
        noPriceReason = null,
        observedPriceMinor = observedPrice.amountCents,
        observedPriceCurrency = CurrencyUnit.of(observedPrice.currency),
        observedCaseSize = observedCaseSize,
        initialReviewCompletedAt = DateTime.parse("2026-06-01T00:00:00Z"),
        qaReviewCompletedAt = null,
        initialReviewBypassStatus = null,
    )
}
