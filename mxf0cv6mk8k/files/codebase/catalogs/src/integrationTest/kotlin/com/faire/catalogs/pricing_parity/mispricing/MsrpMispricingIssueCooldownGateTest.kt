package com.faire.catalogs.pricing_parity.mispricing

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPriceTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.UNDERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.mispricing.metrics.MsrpIssueCooldownGateWouldSkipMetric
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueCreateSkipReason
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueCreateSkipReason.BrandProgramBlocked
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueBatchSummary
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueService
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueValidator
import com.faire.catalogs.settings.MsrpViolationIngestionSettings.MSRP_ISSUE_COOLDOWN_GATE_MODE
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpIssueCooldownGateMode
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpIssueCooldownGateMode.MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpIssueCooldownGateMode.MSRP_ISSUE_COOLDOWN_GATE_MODE_OFF
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpIssueCooldownGateMode.MSRP_ISSUE_COOLDOWN_GATE_MODE_SHADOW
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.Duration
import java.util.UUID

private const val RUN_ID = "run_1"
private const val VIOLATING_REFERENCE_MSRP_CENTS = 1000L
private const val UNDERPRICED_REFERENCE_MSRP_CENTS = 3000L
private const val BATCH_ISSUE_COUNT = 3
private const val EXEMPTION_REASON = "Partnerships pilot brand"
private val ACTOR_USER_TOKEN = Token.generate<USER>()

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
@ExtendWith(TestMetricsExtension::class)
internal class MsrpMispricingIssueCooldownGateTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var service: MsrpMispricingIssueService

    @Inject
    private lateinit var validator: MsrpMispricingIssueValidator

    @Inject
    private lateinit var cooldownService: BrandPricingIssueCooldownService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var brandWithProductFactory: BrandWithProductTestScenario.Factory

    private lateinit var scenario: BrandWithProductTestScenario

    @BeforeEach
    fun setUp() {
        scenario = testScenarioRunner.setup(brandWithProductFactory)
    }

    @Test
    fun `enforce skips create for a brand exempt from one of the issue's programs`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE)
        exempt(MSRP_ENFORCEMENT)
        val issue = issue()

        assertThat(validateOnCreate(issue)).isEqualTo(BrandProgramBlocked(setOf(MSRP_ENFORCEMENT)))
        assertThat(service.create(issue)).isNull()
        assertThat(createdIssueCount()).isEqualTo(0)
    }

    @Test
    fun `enforce skips every issue of an exempt brand batch and counts them in the summary`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE)
        exempt(MSRP_ENFORCEMENT, OVERPRICE_REMEDIATION)

        val summary = service.ingestBrandBatch(scenario.brandToken, RUN_ID, List(BATCH_ISSUE_COUNT) { issue() }).summary

        assertThat(summary).isEqualTo(
            MsrpMispricingIssueBatchSummary(
                createdCount = 0,
                skippedCountByReason = mapOf("BrandProgramBlocked" to BATCH_ISSUE_COUNT),
            ),
        )
        assertThat(createdIssueCount()).isEqualTo(0)
    }

    @Test
    fun `enforce creates an issue when the brand is exempt only from programs the issue is not in`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE)
        exempt(UNDERPRICE_REMEDIATION)

        assertThat(service.create(issue())).isNotNull()
        assertThat(createdIssueCount()).isEqualTo(1)
    }

    @Test
    fun `enforce creates an issue for a brand with no cooldown row`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE)

        assertThat(service.create(issue())).isNotNull()
        assertThat(createdIssueCount()).isEqualTo(1)
    }

    @Test
    fun `enforce creates an issue once the brand's exemption has expired`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE)
        cooldownService.setExemption(
            brandToken = scenario.brandToken,
            programs = setOf(MSRP_ENFORCEMENT, OVERPRICE_REMEDIATION),
            expiresAt = clock.currentDateTime().plusDays(1),
            actorUserToken = ACTOR_USER_TOKEN,
            reason = EXEMPTION_REASON,
        )
        clock.advance(Duration.ofDays(2))

        assertThat(service.create(issue())).isNotNull()
        assertThat(createdIssueCount()).isEqualTo(1)
    }

    @Test
    fun `shadow creates the issues and counts the ones enforce would have skipped`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_SHADOW)
        exempt(OVERPRICE_REMEDIATION)

        repeat(BATCH_ISSUE_COUNT) { assertThat(service.create(issue())).isNotNull() }

        assertThat(createdIssueCount()).isEqualTo(BATCH_ISSUE_COUNT)
        assertThatWouldSkipCount().hasCountOf(BATCH_ISSUE_COUNT)
    }

    @Test
    fun `shadow does not count an issue skipped by a later validation`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_SHADOW)
        exempt(OVERPRICE_REMEDIATION)
        val issue = issue()

        assertThat(service.create(issue)).isNotNull()
        assertThat(service.create(issue)).isNull()

        assertThat(createdIssueCount()).isEqualTo(1)
        assertThatWouldSkipCount().hasCountOf(1)
    }

    @Test
    fun `shadow skips every issue of an exempt brand batch and counts no would-skips`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_SHADOW)
        exempt(OVERPRICE_REMEDIATION)

        val summary = service.ingestBrandBatch(scenario.brandToken, RUN_ID, List(BATCH_ISSUE_COUNT) { issue() }).summary

        assertThat(summary).isEqualTo(
            MsrpMispricingIssueBatchSummary(
                createdCount = 0,
                skippedCountByReason = mapOf("BrandProgramBlocked" to BATCH_ISSUE_COUNT),
            ),
        )
        assertThat(createdIssueCount()).isEqualTo(0)
        assertThatMetric(MsrpIssueCooldownGateWouldSkipMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `off skips an exempt brand's issue in the batch path but creates it in the stream path`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_OFF)
        exempt(MSRP_ENFORCEMENT, OVERPRICE_REMEDIATION)
        val issue = issue()

        val summary = service.ingestBrandBatch(scenario.brandToken, RUN_ID, listOf(issue)).summary

        assertThat(summary).isEqualTo(
            MsrpMispricingIssueBatchSummary(createdCount = 0, skippedCountByReason = mapOf("BrandProgramBlocked" to 1)),
        )
        assertThat(createdIssueCount()).isEqualTo(0)
        assertThat(service.create(issue)).isNotNull()
        assertThat(createdIssueCount()).isEqualTo(1)
    }

    @Test
    fun `off plans a batch skip only for issues in a program the brand is exempt from`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_OFF)
        exempt(MSRP_ENFORCEMENT)

        val plannedIssues = service.planBrandBatch(
            scenario.brandToken,
            listOf(issue(), issue(issueType = UNDERPRICED, referenceMsrpCents = UNDERPRICED_REFERENCE_MSRP_CENTS)),
        )

        assertThat(plannedIssues.map { it.skipReason })
            .containsExactly(BrandProgramBlocked(setOf(MSRP_ENFORCEMENT)), null)
    }

    private fun setMode(mode: MsrpIssueCooldownGateMode) {
        settingsMutator.writeSingleValue(MSRP_ISSUE_COOLDOWN_GATE_MODE, mode)
    }

    private fun exempt(vararg programs: PricingProgram) {
        cooldownService.setExemption(
            brandToken = scenario.brandToken,
            programs = programs.toSet(),
            expiresAt = clock.currentDateTime().plusDays(30),
            actorUserToken = ACTOR_USER_TOKEN,
            reason = EXEMPTION_REASON,
        )
    }

    private fun assertThatWouldSkipCount(): MetricAssert.CounterAssert<MsrpIssueCooldownGateWouldSkipMetric, Long> =
        assertThatMetric(MsrpIssueCooldownGateWouldSkipMetric)
            .withLabels(MsrpIssueCooldownGateWouldSkipMetric.Labels.SOURCE withValue BRAND_WEBSITE)

    private fun validateOnCreate(issue: MsrpMispricingIssue): MispricingIssueCreateSkipReason? =
        transactor.callPrimaryReadOnly { session -> validator.validateOnCreate(session, issue) }

    private fun createdIssueCount(): Int = transactor.callPrimaryReadOnly { session ->
        session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.brandToken, scenario.brandToken)
        }.list().size
    }

    private fun issue(
        issueType: ProductUniverseProductOptionPriceIssueType = OVERPRICED,
        referenceMsrpCents: Long = VIOLATING_REFERENCE_MSRP_CENTS,
    ): MsrpMispricingIssue = MsrpMispricingIssue(
        brandToken = scenario.brandToken,
        productOptionToken = scenario.product.options.single().token!!.toToken(),
        productToken = scenario.productToken,
        referenceMsrpCents = referenceMsrpCents,
        currency = "USD",
        pageOptionToken = null,
        canonicalCrawlToken = "cc_${UUID.randomUUID()}",
        capturedAt = clock.currentDateTime(),
        status = PENDING,
        rankingScore = null,
        isEgregious = null,
        sourceUrl = null,
        sellerRelationship = null,
        source = BRAND_WEBSITE,
        issueType = issueType,
        sourceProductOptionName = null,
    )
}
