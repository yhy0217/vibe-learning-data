package com.faire.catalogs.pricing_parity.msrp_review

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.MsrpReviewAuditTestHelper
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.mispricing.metrics.MsrpIssueCooldownGateWouldSkipMetric
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewResultWriter
import com.faire.catalogs.settings.MsrpViolationIngestionSettings.MSRP_ISSUE_COOLDOWN_GATE_MODE
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpIssueCooldownGateMode
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpIssueCooldownGateMode.MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpIssueCooldownGateMode.MSRP_ISSUE_COOLDOWN_GATE_MODE_SHADOW
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val OPEN_CYCLE_BLOCK_DAYS = 14
private const val EXEMPTION_DAYS = 30
private val ACTOR_USER_TOKEN = Token.generate<USER>()

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
@ExtendWith(TestMetricsExtension::class)
internal class MsrpReviewResultWriterTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var writer: MsrpReviewResultWriter

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var auditTestHelper: MsrpReviewAuditTestHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testScenarioFactory: MsrpReviewCompletedReviewOutputTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var cooldownService: BrandPricingIssueCooldownService

    private val baseTime: DateTime = DateTime.parse("2026-06-01T12:00:00Z")

    private lateinit var scenario: MsrpReviewCompletedReviewOutputTestScenario

    @BeforeEach
    fun setUp() {
        clock.setNow(baseTime)
        scenario = testScenarioRunner.setup(testScenarioFactory)
    }

    @Test
    fun `writes back each verdict and advances audit to READY_FOR_BRAND`() {
        val output = scenario.completedReviewOutput

        writer.writeBackReviewedAudit(output.auditToken)

        transactor.callPrimaryReadOnly { session ->
            val dbAudit = MsrpReviewAuditQueries.findByToken(session, output.auditToken)!!
            assertThat(dbAudit.state).isEqualTo(MsrpReviewAuditState.READY_FOR_BRAND)
            assertThat(dbAudit.readyForBrandAt).isEqualTo(baseTime)

            assertThat(priceStatus(session, output.matchPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
            assertThat(priceStatus(session, output.noMatchPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
            assertThat(priceStatus(session, output.noPricePriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
            assertThat(priceStatus(session, output.differsPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)

            assertThat(reviewStatus(session, output.matchPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_VERIFIED)
            assertThat(reviewStatus(session, output.noMatchPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_REJECTED)
            assertThat(reviewStatus(session, output.noPricePriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_REJECTED)
            assertThat(reviewStatus(session, output.differsPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_REJECTED)

            val dbCorrectedRow = fetchCorrectedPriceForSourcePrice(
                session = session,
                sourcePriceToken = output.differsPriceToken,
                correctedCanonicalCrawlToken = "${MsrpReviewCompletedReviewOutputTestScenario.DIFFERS_CANONICAL_CRAWL_TOKEN}_agent_review_overwrite",
            )
            assertThat(dbCorrectedRow).isNotNull()
            assertThat(dbCorrectedRow!!.referenceMsrp).isEqualTo(output.observedDiffersPrice)
            assertThat(dbCorrectedRow!!.status).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
            assertThat(dbCorrectedRow!!.pageOptionToken)
                .isEqualTo(MsrpReviewCompletedReviewOutputTestScenario.PAGE_OPTION_TOKEN)
            assertThat(dbCorrectedRow!!.capturedAt).isEqualTo(output.qaReviewCompletedAt)
            assertThat(dbCorrectedRow!!.isEgregious).isFalse()
        }
    }

    @Test
    fun `writes auto verdicts for bypassed items`() {
        val output = scenario.completedReviewOutput

        writer.writeBackReviewedAudit(output.auditToken)

        transactor.callPrimaryReadOnly { session ->
            assertThat(priceStatus(session, output.bypassAutoVerifiedPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
            assertThat(reviewStatus(session, output.bypassAutoVerifiedPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_AUTO_VERIFIED)

            assertThat(priceStatus(session, output.bypassAutoRejectedPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
            assertThat(reviewStatus(session, output.bypassAutoRejectedPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_AUTO_REJECTED)
        }
    }

    @Test
    fun `verified verdict resolves the row when the Faire retail price already conforms`() {
        val output = scenario.completedReviewOutput

        writer.writeBackReviewedAudit(output.auditToken)

        transactor.callPrimaryReadOnly { session ->
            val priceToken = output.retailConformance.verifiedConformingPriceToken
            with(ProductUniverseProductOptionPriceQueries.findByToken(session, priceToken)) {
                assertThat(status).isEqualTo(ProductUniverseProductOptionPriceStatus.RESOLVED)
                assertThat(firstResolvedAt).isEqualTo(baseTime)
                assertThat(reviewStatus).isEqualTo(ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_VERIFIED)
            }
        }
    }

    @Test
    fun `auto verified item resolves the row when the Faire retail price already conforms`() {
        val output = scenario.completedReviewOutput

        writer.writeBackReviewedAudit(output.auditToken)

        transactor.callPrimaryReadOnly { session ->
            val priceToken = output.retailConformance.autoVerifiedConformingPriceToken
            assertThat(priceStatus(session, priceToken)).isEqualTo(ProductUniverseProductOptionPriceStatus.RESOLVED)
            assertThat(reviewStatus(session, priceToken))
                .isEqualTo(ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_AUTO_VERIFIED)
        }
    }

    @Test
    fun `verified verdict leaves the row pending when the Faire retail price does not conform`() {
        val output = scenario.completedReviewOutput

        writer.writeBackReviewedAudit(output.auditToken)

        transactor.callPrimaryReadOnly { session ->
            val priceToken = output.retailConformance.verifiedNonConformingPriceToken
            assertThat(priceStatus(session, priceToken)).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
            assertThat(reviewStatus(session, priceToken))
                .isEqualTo(ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_VERIFIED)
        }
    }

    @Test
    fun `second writeback is idempotent`() {
        val output = scenario.completedReviewOutput

        writer.writeBackReviewedAudit(output.auditToken)
        writer.writeBackReviewedAudit(output.auditToken)

        transactor.callPrimaryReadOnly { session ->
            assertThat(
                fetchCorrectedPriceForSourcePrice(
                    session = session,
                    sourcePriceToken = output.differsPriceToken,
                    correctedCanonicalCrawlToken = "${MsrpReviewCompletedReviewOutputTestScenario.DIFFERS_CANONICAL_CRAWL_TOKEN}_agent_review_overwrite",
                ),
            ).isNotNull()
            assertThat(priceStatus(session, output.matchPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
        }
    }

    @Test
    fun `drift within one item resolves per source row`() {
        val output = scenario.completedReviewOutput

        writer.writeBackReviewedAudit(output.auditToken)

        transactor.callPrimaryReadOnly { session ->
            assertThat(priceStatus(session, output.driftPendingPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
            assertThat(priceStatus(session, output.driftInvalidPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)

            assertThat(reviewStatus(session, output.driftPendingPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_VERIFIED)
            assertThat(reviewStatus(session, output.driftInvalidPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_REJECTED)
        }
    }

    @Test
    fun `corrected price for egregious overpricing has isEgregious true`() {
        val output = scenario.completedReviewOutput

        writer.writeBackReviewedAudit(output.auditToken)

        transactor.callPrimaryReadOnly { session ->
            val dbCorrectedRow = fetchCorrectedPriceForSourcePrice(
                session = session,
                sourcePriceToken = output.egregiousPriceToken,
                correctedCanonicalCrawlToken = "${MsrpReviewCompletedReviewOutputTestScenario.EGREGIOUS_CANONICAL_CRAWL_TOKEN}_agent_review_overwrite",
            )
            assertThat(dbCorrectedRow).isNotNull()
            assertThat(dbCorrectedRow!!.isEgregious).isTrue()
        }
    }

    @Test
    fun `brandMatchConfirmed false invalidates the row with no corrected price even when the observed price matches the reference`() {
        val output = scenario.completedReviewOutput

        writer.writeBackReviewedAudit(output.auditToken)

        transactor.callPrimaryReadOnly { session ->
            assertThat(priceStatus(session, output.brandMatchFalseMatchPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
            assertThat(reviewStatus(session, output.brandMatchFalseMatchPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_REJECTED)
        }
    }

    @Test
    fun `brandMatchConfirmed false invalidates the row and inserts no corrected price even though the price differs`() {
        val output = scenario.completedReviewOutput

        writer.writeBackReviewedAudit(output.auditToken)

        transactor.callPrimaryReadOnly { session ->
            assertThat(priceStatus(session, output.brandMatchFalseDiffersPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
            assertThat(reviewStatus(session, output.brandMatchFalseDiffersPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_REJECTED)
            assertThat(
                fetchCorrectedPriceForSourcePrice(
                    session = session,
                    sourcePriceToken = output.brandMatchFalseDiffersPriceToken,
                    correctedCanonicalCrawlToken =
                    "${MsrpReviewCompletedReviewOutputTestScenario.BRAND_MATCH_FALSE_DIFFERS_CANONICAL_CRAWL_TOKEN}_agent_review_overwrite",
                ),
            ).isNull()
        }
    }

    @Test
    fun `null canonical crawl token skips corrected insert for differs verdict`() {
        val output = scenario.completedReviewOutput

        writer.writeBackReviewedAudit(output.auditToken)

        transactor.callPrimaryReadOnly { session ->
            assertThat(priceStatus(session, output.nullCrawlDiffersPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
            assertThat(reviewStatus(session, output.nullCrawlDiffersPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceReviewStatus.QA_REVIEW_MANUALLY_REJECTED)
            assertThat(
                fetchCorrectedPriceForSourcePrice(
                    session = session,
                    sourcePriceToken = output.nullCrawlDiffersPriceToken,
                    correctedCanonicalCrawlToken = "_agent_review_overwrite",
                ),
            ).isNull()
        }
    }

    @Test
    fun `enforce gate inserts the corrected price for a brand blocked by an open batch cycle`() {
        setCooldownGateMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE)
        blockForOpenCycle()

        writer.writeBackReviewedAudit(scenario.completedReviewOutput.auditToken)

        assertCorrectedPriceIsPending(
            sourcePriceToken = scenario.completedReviewOutput.differsPriceToken,
            sourceCanonicalCrawlToken = MsrpReviewCompletedReviewOutputTestScenario.DIFFERS_CANONICAL_CRAWL_TOKEN,
        )
    }

    @Test
    fun `enforce gate inserts the corrected price for a brand exempt from MSRP enforcement`() {
        setCooldownGateMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE)
        cooldownService.setExemption(
            brandToken = scenario.brand.token,
            programs = setOf(MSRP_ENFORCEMENT),
            expiresAt = clock.currentDateTime().plusDays(EXEMPTION_DAYS),
            actorUserToken = ACTOR_USER_TOKEN,
            reason = "Partnerships pilot brand",
        )

        writer.writeBackReviewedAudit(scenario.completedReviewOutput.auditToken)

        assertCorrectedPriceIsPending(
            sourcePriceToken = scenario.completedReviewOutput.differsPriceToken,
            sourceCanonicalCrawlToken = MsrpReviewCompletedReviewOutputTestScenario.DIFFERS_CANONICAL_CRAWL_TOKEN,
        )
    }

    @Test
    fun `enforce gate inserts the corrected price for a brand in post-close cooldown`() {
        setCooldownGateMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE)
        cooldownService.startCooldownsFor(scenario.brand.token, MSRP_ENFORCEMENT)

        writer.writeBackReviewedAudit(scenario.completedReviewOutput.auditToken)

        assertCorrectedPriceIsPending(
            sourcePriceToken = scenario.completedReviewOutput.differsPriceToken,
            sourceCanonicalCrawlToken = MsrpReviewCompletedReviewOutputTestScenario.DIFFERS_CANONICAL_CRAWL_TOKEN,
        )
    }

    @Test
    fun `enforce gate inserts the corrected price of an Amazon issue for a brand blocked by an open batch cycle`() {
        setCooldownGateMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE)
        blockForOpenCycle()

        writer.writeBackReviewedAudit(scenario.completedReviewOutput.auditToken)

        assertCorrectedPriceIsPending(
            sourcePriceToken = scenario.completedReviewOutput.amazonDiffersPriceToken,
            sourceCanonicalCrawlToken = MsrpReviewCompletedReviewOutputTestScenario.AMAZON_DIFFERS_CANONICAL_CRAWL_TOKEN,
        )
    }

    @Test
    fun `shadow gate counts no would-skip for a corrected price of a blocked brand`() {
        setCooldownGateMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_SHADOW)
        blockForOpenCycle()

        writer.writeBackReviewedAudit(scenario.completedReviewOutput.auditToken)

        assertCorrectedPriceIsPending(
            sourcePriceToken = scenario.completedReviewOutput.differsPriceToken,
            sourceCanonicalCrawlToken = MsrpReviewCompletedReviewOutputTestScenario.DIFFERS_CANONICAL_CRAWL_TOKEN,
        )
        assertThatMetric(MsrpIssueCooldownGateWouldSkipMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `paused audit is a no-op`() {
        val output = scenario.completedReviewOutput
        transactor.callPrimary { session ->
            MsrpReviewAuditQueries.findByToken(session, output.auditToken)!!.isPaused = true
        }

        writer.writeBackReviewedAudit(output.auditToken)

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpReviewAuditQueries.findByToken(session, output.auditToken)!!.state)
                .isEqualTo(MsrpReviewAuditState.REVIEWS_COMPLETED)
            assertThat(priceStatus(session, output.matchPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED)
        }
    }

    @Test
    fun `audit not in REVIEWS_COMPLETED is a no-op`() {
        val brand = Token.generate<BRAND>()
        val auditToken = auditTestHelper.createAudit(brand, MsrpReviewAuditState.IN_INITIAL_REVIEW)

        writer.writeBackReviewedAudit(auditToken)

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpReviewAuditQueries.findByToken(session, auditToken)!!.state)
                .isEqualTo(MsrpReviewAuditState.IN_INITIAL_REVIEW)
        }
    }

    @Test
    fun `audit already ready for brand is a no-op`() {
        val output = scenario.completedReviewOutput
        transactor.callPrimary { session ->
            val dbAudit = MsrpReviewAuditQueries.findByToken(session, output.auditToken)!!
            dbAudit.readyForBrandAt = baseTime.minusHours(1)
        }

        writer.writeBackReviewedAudit(output.auditToken)

        transactor.callPrimaryReadOnly { session ->
            assertThat(MsrpReviewAuditQueries.findByToken(session, output.auditToken)!!.state)
                .isEqualTo(MsrpReviewAuditState.REVIEWS_COMPLETED)
            assertThat(priceStatus(session, output.matchPriceToken))
                .isEqualTo(ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED)
        }
    }

    private fun setCooldownGateMode(mode: MsrpIssueCooldownGateMode) {
        settingsMutator.writeSingleValue(MSRP_ISSUE_COOLDOWN_GATE_MODE, mode)
    }

    private fun blockForOpenCycle() {
        transactor.callPrimary { session ->
            cooldownService.blockForOpenCycle(
                session = session,
                brandToken = scenario.brand.token,
                expiresAt = clock.currentDateTime().plusDays(OPEN_CYCLE_BLOCK_DAYS),
            )
        }
    }

    private fun assertCorrectedPriceIsPending(
        sourcePriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        sourceCanonicalCrawlToken: String,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbCorrectedRow = fetchCorrectedPriceForSourcePrice(
                session = session,
                sourcePriceToken = sourcePriceToken,
                correctedCanonicalCrawlToken = "${sourceCanonicalCrawlToken}_agent_review_overwrite",
            )
            assertThat(priceStatus(session, sourcePriceToken)).isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
            assertThat(dbCorrectedRow?.status).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
        }
    }

    private fun priceStatus(
        session: ReadSession,
        priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    ): ProductUniverseProductOptionPriceStatus =
        ProductUniverseProductOptionPriceQueries.findByToken(session, priceToken).status

    private fun reviewStatus(
        session: ReadSession,
        priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    ): ProductUniverseProductOptionPriceReviewStatus? =
        ProductUniverseProductOptionPriceQueries.findByToken(session, priceToken).reviewStatus

    private fun fetchCorrectedPriceForSourcePrice(
        session: ReadSession,
        sourcePriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        correctedCanonicalCrawlToken: String,
    ): DbCatalogProductUniverseProductOptionPrice? =
        ProductUniverseProductOptionPriceQueries.findByProductOptionTokenAndCanonicalCrawlToken(
            session = session,
            productOptionToken = ProductUniverseProductOptionPriceQueries.findByToken(session, sourcePriceToken).productOptionToken,
            canonicalCrawlToken = correctedCanonicalCrawlToken,
        )
}
