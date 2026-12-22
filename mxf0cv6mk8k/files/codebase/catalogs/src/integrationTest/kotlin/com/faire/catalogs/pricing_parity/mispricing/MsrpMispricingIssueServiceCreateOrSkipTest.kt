package com.faire.catalogs.pricing_parity.mispricing

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPriceTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueCreateSkipReason.BrandProgramBlocked
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingIssueCreateSkipReason.DuplicateIssue
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueCreateOutcome
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssueService
import com.faire.catalogs.settings.MsrpViolationIngestionSettings.MSRP_ISSUE_COOLDOWN_GATE_MODE
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpIssueCooldownGateMode.MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID

private const val VIOLATING_REFERENCE_MSRP_CENTS = 1000L
private val ACTOR_USER_TOKEN = Token.generate<USER>()

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpMispricingIssueServiceCreateOrSkipTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var service: MsrpMispricingIssueService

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
    fun `returns the created row's token`() {
        val outcome = service.createOrSkip(issue())

        assertThat(outcome).isInstanceOf(MsrpMispricingIssueCreateOutcome.Created::class.java)
        assertThat(createdIssueTokens()).containsExactly((outcome as MsrpMispricingIssueCreateOutcome.Created).token)
    }

    @Test
    fun `returns DuplicateIssue when the same issue is created twice`() {
        val issue = issue()

        service.createOrSkip(issue)

        assertThat(service.createOrSkip(issue)).isEqualTo(MsrpMispricingIssueCreateOutcome.Skipped(DuplicateIssue))
        assertThat(createdIssueTokens()).hasSize(1)
    }

    @Test
    fun `returns BrandProgramBlocked for a brand exempt from the issue's program in enforce mode`() {
        enforceGateForBrandExemptFromMsrpEnforcement()

        assertThat(service.createOrSkip(issue()))
            .isEqualTo(MsrpMispricingIssueCreateOutcome.Skipped(BrandProgramBlocked(setOf(MSRP_ENFORCEMENT))))
        assertThat(createdIssueTokens()).isEmpty()
    }

    @Test
    fun `creates the issue for a brand exempt from the issue's program in enforce mode when skipping the cooldown check`() {
        enforceGateForBrandExemptFromMsrpEnforcement()

        val outcome = service.createOrSkip(issue(), skipCooldownCheck = true)

        assertThat(outcome).isInstanceOf(MsrpMispricingIssueCreateOutcome.Created::class.java)
        assertThat(createdIssueTokens()).containsExactly((outcome as MsrpMispricingIssueCreateOutcome.Created).token)
    }

    @Test
    fun `create returns the same token as createOrSkip and null when skipped`() {
        val issue = issue()

        val token = service.create(issue)

        assertThat(createdIssueTokens()).containsExactly(token)
        assertThat(service.create(issue)).isNull()
    }

    private fun enforceGateForBrandExemptFromMsrpEnforcement() {
        settingsMutator.writeSingleValue(MSRP_ISSUE_COOLDOWN_GATE_MODE, MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE)
        cooldownService.setExemption(
            brandToken = scenario.brandToken,
            programs = setOf(MSRP_ENFORCEMENT),
            expiresAt = clock.currentDateTime().plusDays(30),
            actorUserToken = ACTOR_USER_TOKEN,
            reason = "Partnerships pilot brand",
        )
    }

    private fun createdIssueTokens(): List<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> = transactor.callPrimaryReadOnly { session ->
        session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.brandToken, scenario.brandToken)
        }.list().map { it.token }
    }

    private fun issue(): MsrpMispricingIssue = MsrpMispricingIssue(
        brandToken = scenario.brandToken,
        productOptionToken = scenario.product.options.single().token!!.toToken(),
        productToken = scenario.productToken,
        referenceMsrpCents = VIOLATING_REFERENCE_MSRP_CENTS,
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
        issueType = OVERPRICED,
        sourceProductOptionName = null,
    )
}
