package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewBrandEligibilityResult
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewCandidatePrice
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewDownrankedBrandFetcher
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewPriceBrandEligibilityChecker
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_POST_AUDIT_COOLOFF_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewPriceBrandEligibilityCheckerTest {
    private val transactor = mockk<Transactor>()
    private val settings = mockk<Settings>()
    private val clock = mockk<Clock>()
    private val readSession = mockk<ReadSession>()
    private val downrankedBrandFetcher = mockk<MsrpReviewDownrankedBrandFetcher>()

    private val now: DateTime = DateTime.parse("2026-05-20T00:00:00Z")

    private val checker = MsrpReviewPriceBrandEligibilityChecker(
        transactor = transactor,
        settings = settings,
        clock = clock,
        msrpReviewDownrankedBrandFetcher = downrankedBrandFetcher,
    )

    @BeforeEach
    fun setUp() {
        mockkObject(MsrpReviewAuditQueries)
        every { clock.currentDateTime() } returns now
        every { settings.get(MSRP_POST_AUDIT_COOLOFF_DAYS) } returns 0
        every { settings.batchRead(any(), BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525) } answers {
            firstArg<Set<Token<BRAND>>>().associateWith { true }
        }
        every {
            transactor.callReplicaReadOnly<Pair<Map<Token<BRAND>, DateTime>, Set<Token<BRAND>>>>(any())
        } answers {
            firstArg<(ReadSession) -> Pair<Map<Token<BRAND>, DateTime>, Set<Token<BRAND>>>>()(readSession)
        }
        every { downrankedBrandFetcher.findDownrankedBrands(any()) } returns setOf()
        stubReadyForBrandAt(mapOf())
        stubBrandsWithActiveAudit(setOf())
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(MsrpReviewAuditQueries)
    }

    @Test
    fun `empty input returns the empty result`() {
        val result = checker.partitionPricesByBrandEligibility(listOf())

        assertThat(result).isEqualTo(MsrpReviewBrandEligibilityResult.EMPTY)
    }

    @Test
    fun `all brands eligible when none are in cool-off`() {
        val price = candidate(Token.generate())

        val result = checker.partitionPricesByBrandEligibility(listOf(price))

        assertThat(result.eligiblePrices).containsExactly(price)
        assertThat(result.notInMsrpEnforcementPriceTokens).isEmpty()
        assertThat(result.coolOffPriceTokens).isEmpty()
    }

    @Test
    fun `brand without enforcement setting has its price skipped as not in MSRP enforcement`() {
        val unenrolledBrand = Token.generate<BRAND>()
        val enrolledBrand = Token.generate<BRAND>()
        every { settings.batchRead(any(), BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525) } answers {
            val brands = firstArg<Set<Token<BRAND>>>()
            brands.associateWith { it == enrolledBrand }
        }
        val skippedPrice = candidate(unenrolledBrand)
        val eligiblePrice = candidate(enrolledBrand)

        val result = checker.partitionPricesByBrandEligibility(listOf(skippedPrice, eligiblePrice))

        assertThat(result.notInMsrpEnforcementPriceTokens).containsExactly(skippedPrice.priceToken)
        assertThat(result.coolOffPriceTokens).isEmpty()
        assertThat(result.eligiblePrices).containsExactly(eligiblePrice)
    }

    @Test
    fun `downranked brand has its price skipped as downranked even with an active audit`() {
        every { settings.get(MSRP_POST_AUDIT_COOLOFF_DAYS) } returns 7
        val downrankedBrand = Token.generate<BRAND>()
        val eligibleBrand = Token.generate<BRAND>()
        every { downrankedBrandFetcher.findDownrankedBrands(setOf(downrankedBrand, eligibleBrand)) } returns
            setOf(downrankedBrand)
        stubReadyForBrandAt(mapOf(downrankedBrand to now.minusDays(3)))
        stubBrandsWithActiveAudit(setOf(downrankedBrand))
        val skippedPrice = candidate(downrankedBrand)
        val eligiblePrice = candidate(eligibleBrand)

        val result = checker.partitionPricesByBrandEligibility(listOf(skippedPrice, eligiblePrice))

        assertThat(result.downrankedPriceTokens).containsExactly(skippedPrice.priceToken)
        assertThat(result.notInMsrpEnforcementPriceTokens).isEmpty()
        assertThat(result.coolOffPriceTokens).isEmpty()
        assertThat(result.eligiblePrices).containsExactly(eligiblePrice)
    }

    @Test
    fun `brand not in MSRP enforcement is not checked for a downrank`() {
        val unenrolledBrand = Token.generate<BRAND>()
        every { settings.batchRead(any(), BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525) } answers {
            firstArg<Set<Token<BRAND>>>().associateWith { false }
        }
        every { downrankedBrandFetcher.findDownrankedBrands(any()) } throws IllegalStateException()
        val price = candidate(unenrolledBrand)

        val result = checker.partitionPricesByBrandEligibility(listOf(price))

        assertThat(result.notInMsrpEnforcementPriceTokens).containsExactly(price.priceToken)
        assertThat(result.downrankedPriceTokens).isEmpty()
    }

    @Test
    fun `brand within the cool-off window has its price skipped as cool-off`() {
        every { settings.get(MSRP_POST_AUDIT_COOLOFF_DAYS) } returns 7
        val coolOffBrand = Token.generate<BRAND>()
        // readyForBrandAt 3 days ago + 7-day cool-off => window ends in the future => in cool-off.
        stubReadyForBrandAt(mapOf(coolOffBrand to now.minusDays(3)))
        val price = candidate(coolOffBrand)

        val result = checker.partitionPricesByBrandEligibility(listOf(price))

        assertThat(result.notInMsrpEnforcementPriceTokens).isEmpty()
        assertThat(result.coolOffPriceTokens).containsExactly(price.priceToken)
        assertThat(result.eligiblePrices).isEmpty()
    }

    @Test
    fun `brand past the cool-off window is eligible`() {
        every { settings.get(MSRP_POST_AUDIT_COOLOFF_DAYS) } returns 7
        val brand = Token.generate<BRAND>()
        // readyForBrandAt 10 days ago + 7-day cool-off => window already ended => eligible.
        stubReadyForBrandAt(mapOf(brand to now.minusDays(10)))
        val price = candidate(brand)

        val result = checker.partitionPricesByBrandEligibility(listOf(price))

        assertThat(result.eligiblePrices).containsExactly(price)
        assertThat(result.notInMsrpEnforcementPriceTokens).isEmpty()
        assertThat(result.coolOffPriceTokens).isEmpty()
    }

    @Test
    fun `brand inside the cool-off window but with an active audit is eligible`() {
        every { settings.get(MSRP_POST_AUDIT_COOLOFF_DAYS) } returns 7
        val brand = Token.generate<BRAND>()
        // readyForBrandAt 3 days ago + 7-day cool-off would normally fall inside the window, but an
        // active audit means the brand should be enqueued (attached to that audit), not cooled off.
        stubReadyForBrandAt(mapOf(brand to now.minusDays(3)))
        stubBrandsWithActiveAudit(setOf(brand))
        val price = candidate(brand)

        val result = checker.partitionPricesByBrandEligibility(listOf(price))

        assertThat(result.eligiblePrices).containsExactly(price)
        assertThat(result.notInMsrpEnforcementPriceTokens).isEmpty()
        assertThat(result.coolOffPriceTokens).isEmpty()
    }

    private fun stubReadyForBrandAt(readyForBrandAtByBrand: Map<Token<BRAND>, DateTime>) {
        every {
            MsrpReviewAuditQueries.findReadyForBrandAtByBrands(session = readSession, brandTokens = any())
        } returns readyForBrandAtByBrand
    }

    private fun stubBrandsWithActiveAudit(brandsWithActiveAudit: Set<Token<BRAND>>) {
        every {
            MsrpReviewAuditQueries.findBrandTokensByStates(
                session = readSession,
                brandTokens = any(),
                states = MsrpReviewAuditState.ACTIVE_STATES,
            )
        } returns brandsWithActiveAudit
    }

    private fun candidate(brandToken: Token<BRAND>): MsrpReviewCandidatePrice =
        MsrpReviewTestFixtures.buildMsrpReviewCandidatePrice(
            brand = brandToken,
            product = Token.generate(),
            option = Token.generate(),
            capturedAt = now,
        )
}
