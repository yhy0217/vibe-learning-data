package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewInitialReviewBypassStatus
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoPriceReason
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.service.ProductUniverseProductOptionPriceResolutionHelper
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewOutputResolver
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewOutputResolver.Action
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewOutputResolverTest {
    private val resolver = MsrpReviewOutputResolver(
        resolutionHelper = ProductUniverseProductOptionPriceResolutionHelper(),
    )

    private val referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD")
    private val observedMsrp = FaireMoney(amountCents = 1500L, currency = "USD")

    @Test
    fun `noMatchReason set returns MarkInvalid`() {
        val action = resolve(
            noMatchReason = MsrpReviewNoMatchReason.SKU,
            noPriceReason = null,
            observedPrice = null,
            faireRetailPrice = null,
        )

        assertThat(action).isEqualTo(Action.MarkInvalid)
    }

    @Test
    fun `noPriceReason set returns MarkInvalid`() {
        val action = resolve(
            noMatchReason = null,
            noPriceReason = MsrpReviewNoPriceReason.PRICE_MISSING_FROM_SOURCE,
            observedPrice = null,
            faireRetailPrice = null,
        )

        assertThat(action).isEqualTo(Action.MarkInvalid)
    }

    @Test
    fun `observed price equal to reference returns MarkPending`() {
        val action = resolve(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = referenceMsrp,
            faireRetailPrice = null,
        )

        assertThat(action).isEqualTo(Action.MarkPending)
    }

    @Test
    fun `observed price differs from reference and no retail price returns MarkInvalid`() {
        val action = resolve(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = observedMsrp,
            faireRetailPrice = null,
        )

        assertThat(action).isEqualTo(Action.MarkInvalid)
    }

    @Test
    fun `same amount but different currency from reference and no retail price returns MarkInvalid`() {
        val observedEur = FaireMoney(amountCents = 1000L, currency = "EUR")

        val action = resolve(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = observedEur,
            faireRetailPrice = null,
        )

        assertThat(action).isEqualTo(Action.MarkInvalid)
    }

    @Test
    fun `missing decision throws invariant error`() {
        assertThatThrownBy {
            resolve(
                noMatchReason = null,
                noPriceReason = null,
                observedPrice = null,
                faireRetailPrice = null,
            )
        }.isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("no decision")
    }

    @Test
    fun `retail price within tolerance of observed MSRP returns MarkInvalid`() {
        val observed = FaireMoney(amountCents = 2000L, currency = "USD")
        val retail = FaireMoney(amountCents = 2100L, currency = "USD")

        val action = resolve(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = observed,
            faireRetailPrice = retail,
        )

        assertThat(action).isEqualTo(Action.MarkInvalid)
    }

    @Test
    fun `retail price egregiously above observed MSRP returns InvalidateAndInsertCorrected with isEgregious true`() {
        val observed = FaireMoney(amountCents = 2000L, currency = "USD")
        val retail = FaireMoney(amountCents = 3001L, currency = "USD")

        val action = resolve(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = observed,
            faireRetailPrice = retail,
        )

        assertThat(action).isEqualTo(Action.InvalidateAndInsertCorrected(observed, isEgregious = true))
    }

    @Test
    fun `retail price above observed but not egregious returns InvalidateAndInsertCorrected with isEgregious false`() {
        val observed = FaireMoney(amountCents = 2000L, currency = "USD")
        val retail = FaireMoney(amountCents = 2400L, currency = "USD")

        val action = resolve(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = observed,
            faireRetailPrice = retail,
        )

        assertThat(action).isEqualTo(Action.InvalidateAndInsertCorrected(observed, isEgregious = false))
    }

    @Test
    fun `AUTO_VERIFIED bypass status returns MarkPending regardless of decision fields`() {
        val action = resolver.resolveAction(
            noMatchReason = MsrpReviewNoMatchReason.SKU,
            noPriceReason = null,
            observedPrice = null,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            faireRetailPrice = null,
            initialReviewBypassStatus = MsrpReviewInitialReviewBypassStatus.AUTO_VERIFIED,
        )

        assertThat(action).isEqualTo(Action.MarkPending)
    }

    @Test
    fun `AUTO_REJECTED bypass status returns MarkInvalid regardless of decision fields`() {
        val action = resolver.resolveAction(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = null,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            faireRetailPrice = null,
            initialReviewBypassStatus = MsrpReviewInitialReviewBypassStatus.AUTO_REJECTED,
        )

        assertThat(action).isEqualTo(Action.MarkInvalid)
    }

    @Test
    fun `null bypass status preserves existing missing decision behaviour`() {
        assertThatThrownBy {
            resolver.resolveAction(
                noMatchReason = null,
                noPriceReason = null,
                observedPrice = null,
                observedCaseSize = 1L,
                rowReferenceMsrp = referenceMsrp,
                faireRetailPrice = null,
                initialReviewBypassStatus = null,
            )
        }.isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("no decision")
    }

    @Test
    fun `brandMatchConfirmed false returns MarkInvalid when unit price equals reference`() {
        val action = resolver.resolveAction(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = referenceMsrp,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            faireRetailPrice = null,
            brandMatchConfirmed = false,
        )

        assertThat(action).isEqualTo(Action.MarkInvalid)
    }

    @Test
    fun `brandMatchConfirmed false returns MarkInvalid when price differs and would otherwise insert a corrected price`() {
        val observed = FaireMoney(amountCents = 2000L, currency = "USD")
        val retail = FaireMoney(amountCents = 2400L, currency = "USD")

        val action = resolver.resolveAction(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = observed,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            faireRetailPrice = retail,
            brandMatchConfirmed = false,
        )

        assertThat(action).isEqualTo(Action.MarkInvalid)
    }

    @Test
    fun `brandMatchConfirmed false returns MarkInvalid when price differs and is already resolved`() {
        val observed = FaireMoney(amountCents = 2000L, currency = "USD")
        val retail = FaireMoney(amountCents = 2100L, currency = "USD")

        val action = resolver.resolveAction(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = observed,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            faireRetailPrice = retail,
            brandMatchConfirmed = false,
        )

        assertThat(action).isEqualTo(Action.MarkInvalid)
    }

    @Test
    fun `brandMatchConfirmed false returns MarkInvalid even when bypass status is AUTO_VERIFIED`() {
        val action = resolver.resolveAction(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = null,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            faireRetailPrice = null,
            initialReviewBypassStatus = MsrpReviewInitialReviewBypassStatus.AUTO_VERIFIED,
            brandMatchConfirmed = false,
        )

        assertThat(action).isEqualTo(Action.MarkInvalid)
    }

    @Test
    fun `brandMatchConfirmed true preserves existing matching behaviour`() {
        val action = resolver.resolveAction(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = referenceMsrp,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            faireRetailPrice = null,
            brandMatchConfirmed = true,
        )

        assertThat(action).isEqualTo(Action.MarkPending)
    }

    @Test
    fun `brandMatchConfirmed null preserves existing matching behaviour`() {
        val action = resolver.resolveAction(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = referenceMsrp,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            faireRetailPrice = null,
            brandMatchConfirmed = null,
        )

        assertThat(action).isEqualTo(Action.MarkPending)
    }

    @Test
    fun `multi-unit case price is converted to a unit price before comparison and correction`() {
        val casePrice = FaireMoney(amountCents = 5000L, currency = "USD")
        val retail = FaireMoney(amountCents = 2000L, currency = "USD")

        val action = resolver.resolveAction(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = casePrice,
            observedCaseSize = 3L,
            rowReferenceMsrp = referenceMsrp,
            faireRetailPrice = retail,
        )

        // ceil(5000 / 3) = 1667, which differs from both the reference (1000) and retail (2000)
        // prices, so the corrected price carries the unit price rather than the raw case price.
        assertThat(action).isEqualTo(
            Action.InvalidateAndInsertCorrected(FaireMoney(amountCents = 1667L, currency = "USD"), isEgregious = false),
        )
    }

    @Test
    fun `multi-unit case price matching the reference unit price returns MarkPending`() {
        val casePrice = FaireMoney(amountCents = 3000L, currency = "USD")

        val action = resolver.resolveAction(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = casePrice,
            observedCaseSize = 3L,
            rowReferenceMsrp = referenceMsrp,
            faireRetailPrice = null,
        )

        assertThat(action).isEqualTo(Action.MarkPending)
    }

    @Test
    fun `retail and observed currency mismatch raises an error`() {
        val observed = FaireMoney(amountCents = 2000L, currency = "USD")
        val retail = FaireMoney(amountCents = 2000L, currency = "EUR")

        assertThatThrownBy {
            resolve(
                noMatchReason = null,
                noPriceReason = null,
                observedPrice = observed,
                faireRetailPrice = retail,
            )
        }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `observed price matches reference with initial review returns INITIAL_REVIEW_MANUALLY_VERIFIED`() {
        val status = resolver.resolveReviewStatus(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = referenceMsrp,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            qaReviewCompleted = false,
        )

        assertThat(status).isEqualTo(ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_MANUALLY_VERIFIED)
    }

    @Test
    fun `noMatchReason set with initial review returns INITIAL_REVIEW_MANUALLY_REJECTED`() {
        val status = resolver.resolveReviewStatus(
            noMatchReason = MsrpReviewNoMatchReason.SKU,
            noPriceReason = null,
            observedPrice = null,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            qaReviewCompleted = false,
        )

        assertThat(status).isEqualTo(ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_MANUALLY_REJECTED)
    }

    @Test
    fun `observed price matches reference with QA review returns QA_REVIEW_MANUALLY_VERIFIED`() {
        val status = resolver.resolveReviewStatus(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = referenceMsrp,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            qaReviewCompleted = true,
        )

        assertThat(status).isEqualTo(ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_VERIFIED)
    }

    @Test
    fun `noMatchReason set with QA review returns QA_REVIEW_MANUALLY_REJECTED`() {
        val status = resolver.resolveReviewStatus(
            noMatchReason = MsrpReviewNoMatchReason.SKU,
            noPriceReason = null,
            observedPrice = null,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            qaReviewCompleted = true,
        )

        assertThat(status).isEqualTo(ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_REJECTED)
    }

    @Test
    fun `differing observed price with QA review returns QA_REVIEW_MANUALLY_REJECTED`() {
        val status = resolver.resolveReviewStatus(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = observedMsrp,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            qaReviewCompleted = true,
        )

        assertThat(status).isEqualTo(ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_REJECTED)
    }

    @Test
    fun `brandMatchConfirmed false returns INITIAL_REVIEW_MANUALLY_REJECTED even when bypass status is AUTO_VERIFIED`() {
        val status = resolver.resolveReviewStatus(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = referenceMsrp,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            qaReviewCompleted = false,
            initialReviewBypassStatus = MsrpReviewInitialReviewBypassStatus.AUTO_VERIFIED,
            brandMatchConfirmed = false,
        )

        assertThat(status).isEqualTo(ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_MANUALLY_REJECTED)
    }

    @Test
    fun `brandMatchConfirmed false returns QA_REVIEW_MANUALLY_REJECTED even when bypass status is AUTO_VERIFIED`() {
        val status = resolver.resolveReviewStatus(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = referenceMsrp,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            qaReviewCompleted = true,
            initialReviewBypassStatus = MsrpReviewInitialReviewBypassStatus.AUTO_VERIFIED,
            brandMatchConfirmed = false,
        )

        assertThat(status).isEqualTo(ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_REJECTED)
    }

    @Test
    fun `AUTO_VERIFIED bypass status returns INITIAL_REVIEW_AUTO_VERIFIED regardless of decision fields`() {
        val status = resolver.resolveReviewStatus(
            noMatchReason = MsrpReviewNoMatchReason.SKU,
            noPriceReason = null,
            observedPrice = null,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            qaReviewCompleted = false,
            initialReviewBypassStatus = MsrpReviewInitialReviewBypassStatus.AUTO_VERIFIED,
        )

        assertThat(status).isEqualTo(ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_AUTO_VERIFIED)
    }

    @Test
    fun `AUTO_REJECTED bypass status returns INITIAL_REVIEW_AUTO_REJECTED regardless of decision fields`() {
        val status = resolver.resolveReviewStatus(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = referenceMsrp,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            qaReviewCompleted = true,
            initialReviewBypassStatus = MsrpReviewInitialReviewBypassStatus.AUTO_REJECTED,
        )

        assertThat(status).isEqualTo(ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_AUTO_REJECTED)
    }

    @Test
    fun `null bypass status preserves existing verified behaviour`() {
        val status = resolver.resolveReviewStatus(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = referenceMsrp,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            qaReviewCompleted = false,
            initialReviewBypassStatus = null,
        )

        assertThat(status).isEqualTo(ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_MANUALLY_VERIFIED)
    }

    @Test
    fun `brandMatchConfirmed false with a matching price and no QA review returns INITIAL_REVIEW_MANUALLY_REJECTED`() {
        val status = resolver.resolveReviewStatus(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = referenceMsrp,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            qaReviewCompleted = false,
            brandMatchConfirmed = false,
        )

        assertThat(status).isEqualTo(ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_MANUALLY_REJECTED)
    }

    @Test
    fun `brandMatchConfirmed false with a matching price and completed QA review returns QA_REVIEW_MANUALLY_REJECTED`() {
        val status = resolver.resolveReviewStatus(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = referenceMsrp,
            observedCaseSize = 1L,
            rowReferenceMsrp = referenceMsrp,
            qaReviewCompleted = true,
            brandMatchConfirmed = false,
        )

        assertThat(status).isEqualTo(ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_REJECTED)
    }

    @Test
    fun `multi-unit case price matching the reference unit price returns INITIAL_REVIEW_MANUALLY_VERIFIED`() {
        val casePrice = FaireMoney(amountCents = 3000L, currency = "USD")

        val status = resolver.resolveReviewStatus(
            noMatchReason = null,
            noPriceReason = null,
            observedPrice = casePrice,
            observedCaseSize = 3L,
            rowReferenceMsrp = referenceMsrp,
            qaReviewCompleted = false,
        )

        assertThat(status).isEqualTo(ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_MANUALLY_VERIFIED)
    }

    private fun resolve(
        noMatchReason: MsrpReviewNoMatchReason?,
        noPriceReason: MsrpReviewNoPriceReason?,
        observedPrice: FaireMoney?,
        faireRetailPrice: FaireMoney?,
        observedCaseSize: Long? = 1L,
    ): Action = resolver.resolveAction(
        noMatchReason = noMatchReason,
        noPriceReason = noPriceReason,
        observedPrice = observedPrice,
        observedCaseSize = observedCaseSize,
        rowReferenceMsrp = referenceMsrp,
        faireRetailPrice = faireRetailPrice,
    )
}
