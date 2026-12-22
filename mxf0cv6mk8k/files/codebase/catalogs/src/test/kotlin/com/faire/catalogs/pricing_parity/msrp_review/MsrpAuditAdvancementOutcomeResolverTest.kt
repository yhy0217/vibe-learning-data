package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewInitialReviewBypassStatus
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries.ReviewedItemOptionWithPrices
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpAuditAdvancementOutcomeResolver
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpAuditAdvancementOutcomeResolver.AuditAdvancementOutcome
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_AUDIT_REVIEW_BYPASS_CONFIG
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.msrp_review.MsrpAuditReviewBypassConfig
import com.faire.proto.pricing_parity.msrp_review.MsrpInitialReviewFixedBypassPolicy
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val SAMPLE_SIZE = 4
private const val AUTO_VERIFY_THRESHOLD = 3
private const val AUTO_REJECT_THRESHOLD = 3

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpAuditAdvancementOutcomeResolverTest {
    private val session = mockk<ReadSession>()
    private val settings = mockk<Settings>()
    private val resolver = MsrpAuditAdvancementOutcomeResolver(
        settings = settings,
    )

    private val auditToken = Token.generate<MSRP_REVIEW_AUDIT>()
    private val referenceMsrp = FaireMoney(amountCents = 1000L, currency = "USD")
    private val differingMsrp = FaireMoney(amountCents = 2000L, currency = "USD")

    @BeforeEach
    fun setUp() {
        mockkObject(MsrpReviewItemQueries)
        mockkObject(ProductUniverseProductOptionPriceQueries)
        every { MsrpReviewItemQueries.countEscalatedItems(session, auditToken) } returns 0L
        stubBypassConfig(sampleSize = SAMPLE_SIZE, autoVerify = AUTO_VERIFY_THRESHOLD, autoReject = AUTO_REJECT_THRESHOLD)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(MsrpReviewItemQueries)
        unmockkObject(ProductUniverseProductOptionPriceQueries)
    }

    @Test
    fun `initial review with required items still pending returns NO_ACTION`() {
        stubPendingRequired(1L)

        assertThat(resolve(MsrpReviewAuditState.IN_INITIAL_REVIEW)).isEqualTo(AuditAdvancementOutcome.NoAction)
    }

    @Test
    fun `initial review with escalated item returns NO_ACTION`() {
        stubPendingRequired(0L)
        every { MsrpReviewItemQueries.countEscalatedItems(session, auditToken) } returns 1L

        assertThat(resolve(MsrpReviewAuditState.IN_INITIAL_REVIEW)).isEqualTo(AuditAdvancementOutcome.NoAction)
    }

    @Test
    fun `initial review where every item was reviewed advances to QA without a bypass verdict`() {
        stubPendingRequired(0L)
        stubTotalCount(2L)
        stubReviewedOptions(matchingItemCount = 1, mismatchingItemCount = 1)

        assertThat(resolve(MsrpReviewAuditState.IN_INITIAL_REVIEW))
            .isEqualTo(AuditAdvancementOutcome.AdvanceToQa(bypassStatus = null))
    }

    @Test
    fun `initial review with fewer reviewed items than sample size requires full review`() {
        stubPendingRequired(0L)
        stubTotalCount(100L)
        // reviewedSampleCount (2) < sampleSize (4), and reviewedSampleCount != totalCount.
        stubReviewedOptions(matchingItemCount = 1, mismatchingItemCount = 1)

        assertThat(resolve(MsrpReviewAuditState.IN_INITIAL_REVIEW))
            .isEqualTo(AuditAdvancementOutcome.RequireFullInitialReview)
    }

    @Test
    fun `initial review with reviewed sample exceeding auto-verify threshold advances to QA as auto-verified`() {
        stubPendingRequired(0L)
        stubTotalCount(100L)
        stubReviewedOptions(matchingItemCount = 4, mismatchingItemCount = 1)

        assertThat(resolve(MsrpReviewAuditState.IN_INITIAL_REVIEW)).isEqualTo(
            AuditAdvancementOutcome.AdvanceToQa(bypassStatus = MsrpReviewInitialReviewBypassStatus.AUTO_VERIFIED),
        )
    }

    @Test
    fun `initial review with reviewed sample exactly meeting auto-verify threshold advances to QA as auto-verified`() {
        stubPendingRequired(0L)
        stubTotalCount(100L)
        stubReviewedOptions(matchingItemCount = 3, mismatchingItemCount = 1)

        assertThat(resolve(MsrpReviewAuditState.IN_INITIAL_REVIEW)).isEqualTo(
            AuditAdvancementOutcome.AdvanceToQa(bypassStatus = MsrpReviewInitialReviewBypassStatus.AUTO_VERIFIED),
        )
    }

    @Test
    fun `initial review with reviewed sample exceeding auto-reject threshold advances to QA as auto-rejected`() {
        stubPendingRequired(0L)
        stubTotalCount(100L)
        stubReviewedOptions(matchingItemCount = 1, mismatchingItemCount = 4)

        assertThat(resolve(MsrpReviewAuditState.IN_INITIAL_REVIEW)).isEqualTo(
            AuditAdvancementOutcome.AdvanceToQa(bypassStatus = MsrpReviewInitialReviewBypassStatus.AUTO_REJECTED),
        )
    }

    @Test
    fun `initial review with reviewed sample exactly meeting auto-reject threshold advances to QA as auto-rejected`() {
        stubPendingRequired(0L)
        stubTotalCount(100L)
        stubReviewedOptions(matchingItemCount = 1, mismatchingItemCount = 3)

        assertThat(resolve(MsrpReviewAuditState.IN_INITIAL_REVIEW)).isEqualTo(
            AuditAdvancementOutcome.AdvanceToQa(bypassStatus = MsrpReviewInitialReviewBypassStatus.AUTO_REJECTED),
        )
    }

    @Test
    fun `initial review with inconclusive reviewed sample requires full review`() {
        stubPendingRequired(0L)
        stubTotalCount(100L)
        stubReviewedOptions(matchingItemCount = 2, mismatchingItemCount = 2)

        assertThat(resolve(MsrpReviewAuditState.IN_INITIAL_REVIEW))
            .isEqualTo(AuditAdvancementOutcome.RequireFullInitialReview)
    }

    @Test
    fun `QA review with pending item returns NO_ACTION`() {
        every { MsrpReviewItemQueries.countItemsPendingQaReview(session, auditToken) } returns 1L

        assertThat(resolve(MsrpReviewAuditState.IN_SECONDARY_REVIEW)).isEqualTo(AuditAdvancementOutcome.NoAction)
    }

    @Test
    fun `QA review fully reviewed returns ADVANCE_TO_REVIEWS_COMPLETED`() {
        every { MsrpReviewItemQueries.countItemsPendingQaReview(session, auditToken) } returns 0L

        assertThat(resolve(MsrpReviewAuditState.IN_SECONDARY_REVIEW))
            .isEqualTo(AuditAdvancementOutcome.AdvanceToReviewsCompleted)
    }

    @Test
    fun `QA review with escalated item returns NO_ACTION`() {
        every { MsrpReviewItemQueries.countItemsPendingQaReview(session, auditToken) } returns 0L
        every { MsrpReviewItemQueries.countEscalatedItems(session, auditToken) } returns 1L

        assertThat(resolve(MsrpReviewAuditState.IN_SECONDARY_REVIEW)).isEqualTo(AuditAdvancementOutcome.NoAction)
    }

    @Test
    fun `REVIEWS_COMPLETED audit returns NO_ACTION`() {
        assertThat(resolve(MsrpReviewAuditState.REVIEWS_COMPLETED)).isEqualTo(AuditAdvancementOutcome.NoAction)
    }

    @Test
    fun `READY_FOR_BRAND audit returns NO_ACTION`() {
        assertThat(resolve(MsrpReviewAuditState.READY_FOR_BRAND)).isEqualTo(AuditAdvancementOutcome.NoAction)
    }

    private fun resolve(state: MsrpReviewAuditState): AuditAdvancementOutcome {
        val dbAudit = mockk<DbMsrpReviewAudit> {
            every { this@mockk.state } returns state
            every { token } returns auditToken
        }
        return resolver.resolveOutcome(session, dbAudit)
    }

    private fun stubBypassConfig(sampleSize: Int, autoVerify: Int, autoReject: Int) {
        every { settings.get(MSRP_AUDIT_REVIEW_BYPASS_CONFIG) } returns MsrpAuditReviewBypassConfig(
            initialReviewFixedPolicy = MsrpInitialReviewFixedBypassPolicy(
                manualReviewSampleSize = sampleSize,
                autoVerifyMatchThreshold = autoVerify,
                autoRejectMismatchThreshold = autoReject,
            ),
        )
    }

    private fun stubPendingRequired(count: Long) {
        every {
            MsrpReviewItemQueries.countItemsPendingInitialReview(session, auditToken, selectRequiredReviewsOnly = true)
        } returns count
    }

    private fun stubTotalCount(count: Long) {
        every { MsrpReviewItemQueries.countTotalItemsForAudit(session, auditToken) } returns count
    }

    /**
     * Stubs the required-review sample with [matchingItemCount] review items whose reviewed price
     * matches the reference MSRP, and [mismatchingItemCount] items whose reviewed price differs.
     */
    private fun stubReviewedOptions(matchingItemCount: Int, mismatchingItemCount: Int) {
        val matchingOptions = (0 until matchingItemCount).map { buildOption(observedPrice = referenceMsrp) }
        val mismatchingOptions = (0 until mismatchingItemCount).map { buildOption(observedPrice = differingMsrp) }
        val allOptions = matchingOptions + mismatchingOptions

        every {
            MsrpReviewItemQueries.findReviewedItemOptionsWithPricesByAudit(
                session = session,
                auditToken = auditToken,
                selectRequiredReviewsOnly = true,
            )
        } returns allOptions

        val dbPrices = allOptions.map { option -> buildDbPrice(session, option.productUniversePriceToken, referenceMsrp) }
        every { ProductUniverseProductOptionPriceQueries.findByTokens(session, any()) } returns dbPrices
    }

    /**
     * [readSession] is a no-op here; it's present to satisfy the `MustHaveTypedSessionWithDbEntity`
     * detekt rule for helpers that return a DbEntity.
     */
    private fun buildDbPrice(
        readSession: ReadSession,
        priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        rowReferenceMsrp: FaireMoney,
    ): DbCatalogProductUniverseProductOptionPrice {
        readSession.hashCode()
        return mockk<DbCatalogProductUniverseProductOptionPrice> {
            every { token } returns priceToken
            every { this@mockk.referenceMsrp } returns rowReferenceMsrp
        }
    }

    private fun buildOption(observedPrice: FaireMoney): ReviewedItemOptionWithPrices = ReviewedItemOptionWithPrices(
        reviewItemToken = Token.generate(),
        productUniversePriceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>(),
        noMatchReason = null,
        noPriceReason = null,
        observedPriceMinor = observedPrice.amountCents,
        observedPriceCurrency = CurrencyUnit.of(observedPrice.currency),
        observedCaseSize = 1L,
        initialReviewCompletedAt = DateTime.parse("2026-06-01T00:00:00Z"),
        qaReviewCompletedAt = null,
        initialReviewBypassStatus = null,
    )
}
