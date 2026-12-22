package com.faire.catalogs.pricing_parity.mispricing

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPriceTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.UNDERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.pricing_parity.cooldown.service.BrandPricingIssueCooldownService
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineResolver
import com.faire.catalogs.pricing_parity.issue_cycle.service.PricingEnforcementDeadlineService
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpViolationSeedPath
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpViolationSeedRequest
import com.faire.catalogs.pricing_parity.mispricing.service.SeedMsrpViolationsService
import com.faire.catalogs.settings.MsrpViolationIngestionSettings.MSRP_ISSUE_COOLDOWN_GATE_MODE
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.product.pricing.SeedMsrpViolationsResponse
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpIssueCooldownGateMode
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpIssueCooldownGateMode.MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpIssueCooldownGateMode.MSRP_ISSUE_COOLDOWN_GATE_MODE_OFF
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val MINUTES_PER_DAY = 24L * 60
private const val CANONICAL_CRAWL_TOKEN = "seed_rerun"
private val ACTOR_USER_TOKEN = Token.generate<USER>()

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class SeedMsrpViolationsServiceTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var service: SeedMsrpViolationsService

    @Inject
    private lateinit var cooldownService: BrandPricingIssueCooldownService

    @Inject
    private lateinit var deadlineService: PricingEnforcementDeadlineService

    @Inject
    private lateinit var deadlineResolver: MsrpEnforcementDeadlineResolver

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var brandWithProductFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var scenario: BrandWithProductTestScenario
    private lateinit var optionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        scenario = testScenarioRunner.setup(brandWithProductFactory)
        optionToken = scenario.product.options.single().token!!.toToken()
    }

    @Test
    fun `stream creates an issue for a brand without an exemption`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE)

        val response = service.seed(request(MsrpViolationSeedPath.STREAM))

        assertThat(response).isEqualTo(
            SeedMsrpViolationsResponse(createdCount = 1, createdProductOptionTokens = listOf(optionToken.id)),
        )
        with(createdIssues().single()) {
            assertThat(status).isEqualTo(PENDING)
            assertThat(source).isEqualTo(BRAND_WEBSITE)
            assertThat(issueType).isEqualTo(OVERPRICED)
            assertThat(isEgregious).isTrue()
            assertThat(canonicalCrawlToken).startsWith("seed_")
        }
    }

    @Test
    fun `seeds at most count options and flags the first egregiousCount of them as egregious`() {
        repeat(3) {
            productBuilderProvider.get()
                .setPricesByWholesale(10_00L)
                .setUnitMultiplier(1L)
                .build(scenario.brand)
        }

        val response = service.seed(request(MsrpViolationSeedPath.STREAM, count = 3, egregiousCount = 2))

        assertThat(response.createdCount).isEqualTo(3)
        assertThat(createdIssues().map { it.isEgregious }).containsExactlyInAnyOrder(true, true, false)
    }

    @Test
    fun `stream in enforce mode skips an exempt brand and reports the blocked programs`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE)
        exempt(MSRP_ENFORCEMENT)

        val response = service.seed(request(MsrpViolationSeedPath.STREAM))

        assertThat(response).isEqualTo(
            SeedMsrpViolationsResponse(
                createdCount = 0,
                skippedCountByReason = mapOf("BrandProgramBlocked" to 1),
                blockedPrograms = listOf(MSRP_ENFORCEMENT.name),
            ),
        )
        assertThat(createdIssues()).isEmpty()
    }

    @Test
    fun `stream follows the gate mode and creates an exempt brand's issue when the gate is off`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_OFF)
        exempt(MSRP_ENFORCEMENT)

        assertThat(service.seed(request(MsrpViolationSeedPath.STREAM)).createdCount).isEqualTo(1)
    }

    @Test
    fun `stream in enforce mode still creates an underpriced issue for a brand exempt from MSRP enforcement`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_ENFORCE)
        exempt(MSRP_ENFORCEMENT)

        val response = service.seed(request(MsrpViolationSeedPath.STREAM, issueType = UNDERPRICED))

        assertThat(response.createdCount).isEqualTo(1)
        assertThat(createdIssues().single().issueType).isEqualTo(UNDERPRICED)
    }

    @Test
    fun `brand batch skips an exempt brand even when the stream gate is off`() {
        setMode(MSRP_ISSUE_COOLDOWN_GATE_MODE_OFF)
        exempt(MSRP_ENFORCEMENT)

        val response = service.seed(request(MsrpViolationSeedPath.BRAND_BATCH))

        assertThat(response).isEqualTo(
            SeedMsrpViolationsResponse(
                createdCount = 0,
                skippedCountByReason = mapOf("BrandProgramBlocked" to 1),
                blockedPrograms = listOf(MSRP_ENFORCEMENT.name),
            ),
        )
        assertThat(createdIssues()).isEmpty()
    }

    @Test
    fun `brand batch creates the issues and opens a cycle for a brand without an exemption when asked to`() {
        val response = service.seed(request(MsrpViolationSeedPath.BRAND_BATCH, openCycle = true))

        assertThat(response.createdCount).isEqualTo(1)
        assertThat(response.createdProductOptionTokens).containsExactly(optionToken.id)
        assertThat(response.cycleToken).isNotNull()
        assertThat(createdIssues()).hasSize(1)
    }

    @Test
    fun `brand batch does not open a cycle when openCycle is false`() {
        val response = service.seed(request(MsrpViolationSeedPath.BRAND_BATCH, openCycle = false))

        assertThat(response.createdCount).isEqualTo(1)
        assertThat(response.cycleToken).isNull()
    }

    @Test
    fun `a stream rerun with the same canonical crawl token is skipped as a duplicate`() {
        service.seed(request(MsrpViolationSeedPath.STREAM, canonicalCrawlToken = CANONICAL_CRAWL_TOKEN))

        val rerun = service.seed(request(MsrpViolationSeedPath.STREAM, canonicalCrawlToken = CANONICAL_CRAWL_TOKEN))

        assertThat(rerun).isEqualTo(
            SeedMsrpViolationsResponse(createdCount = 0, skippedCountByReason = mapOf("DuplicateIssue" to 1)),
        )
        assertThat(createdIssues()).hasSize(1)
    }

    @Test
    fun `a brand batch rerun without a cycle and with the same canonical crawl token is skipped as a duplicate`() {
        val batch = request(
            MsrpViolationSeedPath.BRAND_BATCH,
            canonicalCrawlToken = CANONICAL_CRAWL_TOKEN,
            openCycle = false,
        )
        service.seed(batch)

        assertThat(service.seed(batch)).isEqualTo(
            SeedMsrpViolationsResponse(createdCount = 0, skippedCountByReason = mapOf("DuplicateIssue" to 1)),
        )
        assertThat(createdIssues()).hasSize(1)
    }

    @Test
    fun `a brand batch that opens a cycle blocks the brand's next brand batch`() {
        service.seed(request(MsrpViolationSeedPath.BRAND_BATCH, openCycle = true))

        val next = service.seed(request(MsrpViolationSeedPath.BRAND_BATCH))

        assertThat(next.createdCount).isEqualTo(0)
        assertThat(next.skippedCountByReason).isEqualTo(mapOf("BrandProgramBlocked" to 1))
    }

    @Test
    fun `brand batch stamps a future deadline on the cycle and ready for actions on the issues`() {
        val response = service.seed(
            request(
                MsrpViolationSeedPath.BRAND_BATCH,
                openCycle = true,
                actionDeadlineOffsetMinutes = 6 * MINUTES_PER_DAY,
            ),
        )

        val deadline = clock.currentDateTime().plusDays(6)
        assertThat(cycleDeadline(response)).isEqualTo(deadline)
        assertThat(createdIssues().single().readyForActionsAt)
            .isEqualTo(deadline.minusDays(settings.get(EGREGIOUS_RESOLUTION_DEADLINE_DAYS).toInt()))
    }

    @Test
    fun `brand batch seeds a deadline the brand sees before and after an extension`() {
        val response = service.seed(
            request(
                MsrpViolationSeedPath.BRAND_BATCH,
                openCycle = true,
                actionDeadlineOffsetMinutes = 6 * MINUTES_PER_DAY,
            ),
        )
        assertThat(brandFacingDeadline()).isEqualTo(cycleDeadline(response))

        val extendedDeadline = clock.currentDateTime().plusDays(14).withMillisOfSecond(0)
        deadlineService.extendDeadline(
            brandToken = scenario.brandToken,
            newDeadlineAt = extendedDeadline,
            reason = "Staging seeding test",
            actorUserToken = ACTOR_USER_TOKEN,
        )

        assertThat(cycleDeadline(response)).isEqualTo(extendedDeadline)
        assertThat(brandFacingDeadline()).isEqualTo(extendedDeadline)
    }

    @Test
    fun `brand batch stamps a deadline in the past for a negative offset`() {
        val response = service.seed(
            request(
                MsrpViolationSeedPath.BRAND_BATCH,
                openCycle = true,
                actionDeadlineOffsetMinutes = -MINUTES_PER_DAY,
            ),
        )

        assertThat(cycleDeadline(response)).isEqualTo(clock.currentDateTime().minusDays(1))
    }

    @Test
    fun `brand batch stamps a deadline within hours for a same-day offset`() {
        val response = service.seed(
            request(MsrpViolationSeedPath.BRAND_BATCH, openCycle = true, actionDeadlineOffsetMinutes = 180),
        )

        assertThat(cycleDeadline(response)).isEqualTo(clock.currentDateTime().plusHours(3))
    }

    @Test
    fun `brand batch leaves the cycle unstamped without an offset`() {
        val response = service.seed(request(MsrpViolationSeedPath.BRAND_BATCH, openCycle = true))

        assertThat(cycleDeadline(response)).isNull()
        assertThat(createdIssues().single().readyForActionsAt).isNull()
    }

    @Test
    fun `backdates the capture of the created issues`() {
        service.seed(request(MsrpViolationSeedPath.BRAND_BATCH, openCycle = true, capturedDaysAgo = 45))

        assertThat(createdIssues().single().capturedAt).isEqualTo(clock.currentDateTime().minusDays(45))
    }

    private fun cycleDeadline(response: SeedMsrpViolationsResponse): DateTime? =
        transactor.callPrimaryReadOnly { session ->
            BrandPricingIssueCycleQueries.findByToken(session, response.cycleToken!!.toToken()).actionDeadlineAt
        }

    private fun brandFacingDeadline(): DateTime? {
        val readyForActionsAt = createdIssues().single().readyForActionsAt
        return transactor.callPrimaryReadOnly { session ->
            deadlineResolver.issueDeadlinesFor(session, scenario.brandToken).deadlineOf(readyForActionsAt)
        }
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
            reason = "Staging seeding test",
        )
    }

    private fun createdIssues() = transactor.callPrimaryReadOnly { session ->
        session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { prices ->
            addEq(prices.brandToken, scenario.brandToken)
        }.list()
    }

    private fun request(
        path: MsrpViolationSeedPath,
        issueType: ProductUniverseProductOptionPriceIssueType = OVERPRICED,
        canonicalCrawlToken: String? = null,
        openCycle: Boolean = false,
        actionDeadlineOffsetMinutes: Long? = null,
        capturedDaysAgo: Int = 0,
        count: Int = 1,
        egregiousCount: Int = 1,
    ): MsrpViolationSeedRequest = MsrpViolationSeedRequest(
        brandToken = scenario.brandToken,
        path = path,
        count = count,
        egregiousCount = egregiousCount,
        issueType = issueType,
        source = BRAND_WEBSITE,
        status = PENDING,
        canonicalCrawlToken = canonicalCrawlToken,
        openCycle = openCycle,
        actionDeadlineOffsetMinutes = actionDeadlineOffsetMinutes,
        capturedDaysAgo = capturedDaysAgo,
    )
}
