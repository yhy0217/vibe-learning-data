package com.faire.catalogs.pricing_parity.mispricing

import com.faire.api.isIllegalStateException
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.UNDERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldowns
import com.faire.catalogs.pricing_parity.mispricing.metrics.MsrpIssueCooldownGateWouldSkipMetric
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueCreateSkipReason.BrandProgramBlocked
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpIssueCooldownGate
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue
import com.faire.catalogs.settings.MsrpViolationIngestionSettings.MSRP_ISSUE_COOLDOWN_GATE_MODE
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.persistence.WriteSession
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpIssueCooldownGateMode
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpIssueCooldownGateMode.MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpIssueCooldownGateMode.MSRP_ISSUE_COOLDOWN_GATE_MODE_OFF
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpIssueCooldownGateMode.MSRP_ISSUE_COOLDOWN_GATE_MODE_SHADOW
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private val BLOCKED_BRAND_TOKEN = Token.generate<BRAND>()
private val OTHER_BRAND_TOKEN = Token.generate<BRAND>()
private val COOLDOWN_EXPIRES_AT = DateTime.parse("2030-01-01T00:00:00Z")
private const val LOOKUP_FAILED_MESSAGE = "lookup failed"

@TagProductArea(ProductArea.PRICING_PARITY)
@ExtendWith(TestMetricsExtension::class)
internal class MsrpIssueCooldownGateTest {
    private val cooldownService = mockk<BrandPricingIssueCooldownService>()
    private val settings = mockk<Settings>()
    private val session = mockk<WriteSession>()
    private val postCommitTasks = mutableListOf<Runnable>()
    private val gate = MsrpIssueCooldownGate(cooldownService, settings)

    @BeforeEach
    fun setUp() {
        every { session.addPostCommitTask(any<Runnable>()) } answers { postCommitTasks += firstArg<Runnable>() }
    }

    @Test
    fun `enforce skips an issue whose brand is blocked for one of its programs`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE)
        block(BLOCKED_BRAND_TOKEN, MSRP_ENFORCEMENT, UNDERPRICE_REMEDIATION)
        val issue = issue(BLOCKED_BRAND_TOKEN)

        assertThat(gate.enforcementFor(listOf(issue)).validate(issue))
            .isEqualTo(BrandProgramBlocked(setOf(MSRP_ENFORCEMENT)))
    }

    @Test
    fun `enforce does not skip an issue whose brand is blocked only for other programs`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE)
        block(BLOCKED_BRAND_TOKEN, UNDERPRICE_REMEDIATION)
        val issue = issue(BLOCKED_BRAND_TOKEN)

        assertThat(gate.enforcementFor(listOf(issue)).validate(issue)).isNull()
    }

    @Test
    fun `enforce propagates a failed cooldown lookup`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE)
        failLookup(BLOCKED_BRAND_TOKEN)

        assertThatThrownBy { gate.enforcementFor(listOf(issue(BLOCKED_BRAND_TOKEN))) }
            .isIllegalStateException(LOOKUP_FAILED_MESSAGE)
    }

    @Test
    fun `enforce does not record created issues`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE)
        block(BLOCKED_BRAND_TOKEN, MSRP_ENFORCEMENT)

        gate.recordCreated(session, listOf(issue(BLOCKED_BRAND_TOKEN)))

        assertThat(postCommitTasks).isEmpty()
    }

    @Test
    fun `shadow never skips and does not look up cooldowns while validating`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_SHADOW)
        val issue = issue(BLOCKED_BRAND_TOKEN)

        assertThat(gate.enforcementFor(listOf(issue)).validate(issue)).isNull()
        verify(exactly = 0) { cooldownService.getCooldowns(any()) }
    }

    @Test
    fun `shadow counts the created issues enforce would have skipped once the session commits`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_SHADOW)
        block(BLOCKED_BRAND_TOKEN, OVERPRICE_REMEDIATION)
        block(OTHER_BRAND_TOKEN)
        val blockedIssues = List(2) { issue(BLOCKED_BRAND_TOKEN) }

        gate.recordCreated(session, blockedIssues + issue(OTHER_BRAND_TOKEN))

        assertThatMetric(MsrpIssueCooldownGateWouldSkipMetric).withAnyLabels().recordedNoMetrics()
        postCommitTasks.single().run()
        assertThatMetric(MsrpIssueCooldownGateWouldSkipMetric)
            .withLabels(MsrpIssueCooldownGateWouldSkipMetric.Labels.SOURCE withValue BRAND_WEBSITE)
            .hasCountOf(blockedIssues.size)
    }

    @Test
    fun `shadow records nothing when no created issue is blocked`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_SHADOW)
        block(OTHER_BRAND_TOKEN)

        gate.recordCreated(session, listOf(issue(OTHER_BRAND_TOKEN)))

        assertThat(postCommitTasks).isEmpty()
    }

    @Test
    fun `shadow treats a failed cooldown lookup as no blocks`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_SHADOW)
        failLookup(BLOCKED_BRAND_TOKEN)

        gate.recordCreated(session, listOf(issue(BLOCKED_BRAND_TOKEN)))

        assertThat(postCommitTasks).isEmpty()
    }

    @Test
    fun `always enforce skips an issue whose brand is blocked for one of its programs while the gate is off`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_OFF)
        block(BLOCKED_BRAND_TOKEN, MSRP_ENFORCEMENT, UNDERPRICE_REMEDIATION)
        val issue = issue(BLOCKED_BRAND_TOKEN)

        assertThat(gate.alwaysEnforceFor(listOf(issue)).validate(issue))
            .isEqualTo(BrandProgramBlocked(setOf(MSRP_ENFORCEMENT)))
    }

    @Test
    fun `always enforce does not skip an issue whose brand is blocked only for other programs`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_OFF)
        block(BLOCKED_BRAND_TOKEN, UNDERPRICE_REMEDIATION)
        val issue = issue(BLOCKED_BRAND_TOKEN)

        assertThat(gate.alwaysEnforceFor(listOf(issue)).validate(issue)).isNull()
    }

    @Test
    fun `off neither looks up cooldowns nor skips nor records`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_OFF)
        val issue = issue(BLOCKED_BRAND_TOKEN)

        assertThat(gate.enforcementFor(listOf(issue)).validate(issue)).isNull()
        gate.recordCreated(session, listOf(issue))

        assertThat(postCommitTasks).isEmpty()
        verify(exactly = 0) { cooldownService.getCooldowns(any()) }
    }

    private fun setMode(mode: MsrpIssueCooldownGateMode) {
        every { settings.get(MSRP_ISSUE_COOLDOWN_GATE_MODE) } returns mode
    }

    private fun block(brandToken: Token<BRAND>, vararg programs: PricingProgram) {
        every { cooldownService.getCooldowns(brandToken) } returns BrandPricingIssueCooldowns(
            cooldownExpirations = programs.associateWith { COOLDOWN_EXPIRES_AT },
        )
    }

    private fun failLookup(brandToken: Token<BRAND>) {
        every { cooldownService.getCooldowns(brandToken) } throws IllegalStateException(LOOKUP_FAILED_MESSAGE)
    }

    private fun issue(brandToken: Token<BRAND>): MsrpMispricingIssue = MsrpMispricingIssue(
        brandToken = brandToken,
        productOptionToken = Token.generate(),
        productToken = Token.generate(),
        referenceMsrpCents = 1000L,
        currency = "USD",
        pageOptionToken = null,
        canonicalCrawlToken = null,
        capturedAt = COOLDOWN_EXPIRES_AT,
        status = PENDING,
        rankingScore = null,
        isEgregious = null,
        sourceUrl = null,
        sellerRelationship = null,
        source = BRAND_WEBSITE,
        issueType = OVERPRICED,
        sourceProductOptionName = null,
    )
}
