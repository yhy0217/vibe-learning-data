package com.faire.catalogs.pricing_parity.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.BrandPricingIssueCycleTestHelper
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.OVERPRICE_REMEDIATION
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val RESOLUTION_DEADLINE_DAYS = 10

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssueCycleActionDeadlineBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var cycleTestHelper: BrandPricingIssueCycleTestHelper

    @Inject
    private lateinit var priceTestHelper: ProductUniverseProductOptionPriceTestHelper

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandToken: Token<BRAND>
    private lateinit var windowStart: DateTime

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(EGREGIOUS_RESOLUTION_DEADLINE_DAYS, RESOLUTION_DEADLINE_DAYS.toLong())
        brandToken = createBrand()
        windowStart = clock.currentDateTime().minusDays(2)
    }

    @Test
    fun `fills an open MSRP cycle with its earliest pending stamp plus the resolution deadline`() {
        val cycleToken = cycleTestHelper.createCycle(brandToken, MSRP_ENFORCEMENT, windowStart)
        createStampedIssue(brandToken, readyForActionsAt = windowStart.plusHours(1))
        createStampedIssue(brandToken, readyForActionsAt = windowStart)

        runBackfill()

        assertThat(cycleTestHelper.findActionDeadlineAt(cycleToken)).isEqualTo(windowStart.plusDays(RESOLUTION_DEADLINE_DAYS))
    }

    @Test
    fun `fills an open Amazon cycle`() {
        val cycleToken = cycleTestHelper.createCycle(brandToken, AMAZON_ENFORCEMENT, windowStart)
        createStampedIssue(brandToken, readyForActionsAt = windowStart, source = ProductUniverseProductOptionPriceSource.AMAZON)

        runBackfill()

        assertThat(cycleTestHelper.findActionDeadlineAt(cycleToken)).isEqualTo(windowStart.plusDays(RESOLUTION_DEADLINE_DAYS))
    }

    @Test
    fun `never overwrites a stored deadline`() {
        val storedDeadline = windowStart.plusDays(RESOLUTION_DEADLINE_DAYS + 14)
        val cycleToken = cycleTestHelper.createCycle(
            brandToken = brandToken,
            program = MSRP_ENFORCEMENT,
            windowStart = windowStart,
            actionDeadlineAt = storedDeadline,
        )
        createStampedIssue(brandToken, readyForActionsAt = windowStart)

        runBackfill()

        assertThat(cycleTestHelper.findActionDeadlineAt(cycleToken)).isEqualTo(storedDeadline)
    }

    @Test
    fun `ignores pending stamps from before the cycle window`() {
        val cycleToken = cycleTestHelper.createCycle(brandToken, MSRP_ENFORCEMENT, windowStart)
        createStampedIssue(brandToken, readyForActionsAt = windowStart.minusDays(5))
        createStampedIssue(brandToken, readyForActionsAt = windowStart)

        runBackfill()

        assertThat(cycleTestHelper.findActionDeadlineAt(cycleToken)).isEqualTo(windowStart.plusDays(RESOLUTION_DEADLINE_DAYS))
    }

    @Test
    fun `leaves closed, non-enforcement and unstamped cycles empty`() {
        val closedBrandToken = createBrand()
        val closedCycleToken = cycleTestHelper.createCycle(
            brandToken = closedBrandToken,
            program = MSRP_ENFORCEMENT,
            windowStart = windowStart,
            windowEnd = clock.currentDateTime().minusDays(1),
        )
        createStampedIssue(closedBrandToken, readyForActionsAt = windowStart)
        val remediationBrandToken = createBrand()
        val remediationCycleToken = cycleTestHelper.createCycle(remediationBrandToken, OVERPRICE_REMEDIATION, windowStart)
        createStampedIssue(remediationBrandToken, readyForActionsAt = windowStart)
        val unstampedCycleToken = cycleTestHelper.createCycle(brandToken, MSRP_ENFORCEMENT, windowStart)
        createStampedIssue(brandToken, readyForActionsAt = windowStart, status = ProductUniverseProductOptionPriceStatus.RESOLVED)

        runBackfill()

        assertThat(listOf(closedCycleToken, remediationCycleToken, unstampedCycleToken).map(cycleTestHelper::findActionDeadlineAt))
            .containsOnlyNulls()
    }

    @Test
    fun `dry run writes nothing`() {
        val cycleToken = cycleTestHelper.createCycle(brandToken, MSRP_ENFORCEMENT, windowStart)
        createStampedIssue(brandToken, readyForActionsAt = windowStart)

        runBackfill(dryRun = true)

        assertThat(cycleTestHelper.findActionDeadlineAt(cycleToken)).isNull()
    }

    @Test
    fun `brandTokens restricts the run to the listed brands`() {
        val otherBrandToken = createBrand()
        val cycleToken = cycleTestHelper.createCycle(brandToken, MSRP_ENFORCEMENT, windowStart)
        val otherCycleToken = cycleTestHelper.createCycle(otherBrandToken, MSRP_ENFORCEMENT, windowStart)
        createStampedIssue(brandToken, readyForActionsAt = windowStart)
        createStampedIssue(otherBrandToken, readyForActionsAt = windowStart)

        runBackfill(brandTokens = listOf(brandToken))

        assertThat(cycleTestHelper.findActionDeadlineAt(cycleToken)).isEqualTo(windowStart.plusDays(RESOLUTION_DEADLINE_DAYS))
        assertThat(cycleTestHelper.findActionDeadlineAt(otherCycleToken)).isNull()
    }

    private fun createBrand(): Token<BRAND> = brandBuilderProvider.get().build().token

    private fun createStampedIssue(
        issueBrandToken: Token<BRAND>,
        readyForActionsAt: DateTime,
        status: ProductUniverseProductOptionPriceStatus = ProductUniverseProductOptionPriceStatus.PENDING,
        source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
    ) {
        priceTestHelper.createPricingIssueTokens(
            brandToken = issueBrandToken,
            capturedAt = readyForActionsAt.minusDays(1),
            status = status,
            source = source,
            isEgregious = true,
            readyForActionsAt = readyForActionsAt,
        )
    }

    private fun runBackfill(
        brandTokens: List<Token<BRAND>> = listOf(),
        dryRun: Boolean = false,
    ) {
        backfila.runBackfill<BrandPricingIssueCycleActionDeadlineBackfill, BrandPricingIssueCycleActionDeadlineBackfill.Params>(
            dryRun = dryRun,
            params = BrandPricingIssueCycleActionDeadlineBackfill.Params(brandTokens = brandTokens.joinToString(",") { it.id }),
        )
    }
}
