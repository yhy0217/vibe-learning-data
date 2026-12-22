package com.faire.catalogs.pricing_parity.enforcement

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.AMAZON_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.MsrpEnforcementIssueScope
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadline
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineResolver
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineSource.DERIVED
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineSource.STORED
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementIssueDeadlines
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycle
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.ReadSession
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private const val RESOLUTION_DEADLINE_DAYS = 14
private const val LOOKBACK_DAYS = 20

private val STORED_DEADLINE_AT = DateTime.parse("2026-10-21T23:59:59Z")
private val EARLIEST_READY_FOR_ACTIONS_AT = DateTime.parse("2026-10-01T09:00:00Z")

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementDeadlineResolverTest {
    private val session = mockk<ReadSession>()
    private val settings = mockk<Settings>()
    private val clock = TestClock()
    private val brandPricingIssuesCycleService = mockk<BrandPricingIssuesCycleService>()
    private val resolver = MsrpEnforcementDeadlineResolver(
        clock = clock,
        settings = settings,
        brandPricingIssuesCycleService = brandPricingIssuesCycleService,
    )

    private val brandToken = Token.generate<BRAND>()

    @BeforeEach
    fun setUp() {
        mockkObject(ProductUniverseProductOptionPriceQueries)
        every { settings.get(EGREGIOUS_RESOLUTION_DEADLINE_DAYS) } returns RESOLUTION_DEADLINE_DAYS.toLong()
        every { settings.get(PENDING_PRICE_LOOKBACK_DAYS) } returns LOOKBACK_DAYS.toLong()
        every { settings.get(MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013) } returns true
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ProductUniverseProductOptionPriceQueries)
    }

    @ParameterizedTest
    @EnumSource(value = PricingProgram::class, names = ["MSRP_ENFORCEMENT", "AMAZON_ENFORCEMENT"])
    fun `returns the stored deadline of an open MSRP or Amazon cycle when it ends after its issues' own window`(
        program: PricingProgram,
    ) {
        val windowStart = clock.currentDateTime()
        val storedDeadlineAt = windowStart.plusDays(RESOLUTION_DEADLINE_DAYS + 7)
        stubOpenCycle(program = program, actionDeadlineAt = storedDeadlineAt)
        stubEarliestInCycleReadyForActionsAt(windowStart, windowStart = windowStart)

        assertThat(resolver.deadlineFor(session, brandToken)).isEqualTo(storedDeadline(storedDeadlineAt))
    }

    @Test
    fun `floors the stored deadline at the earliest in-cycle issue's own window`() {
        val windowStart = clock.currentDateTime()
        stubOpenCycle(program = MSRP_ENFORCEMENT, actionDeadlineAt = windowStart.plusDays(3))
        stubEarliestInCycleReadyForActionsAt(windowStart, windowStart = windowStart)

        assertThat(resolver.deadlineFor(session, brandToken))
            .isEqualTo(storedDeadline(windowStart.plusDays(RESOLUTION_DEADLINE_DAYS)))
    }

    @Test
    fun `returns the stored deadline when no pending issue is stamped in the open cycle`() {
        val windowStart = clock.currentDateTime()
        val storedDeadlineAt = windowStart.plusDays(3)
        stubOpenCycle(program = MSRP_ENFORCEMENT, actionDeadlineAt = storedDeadlineAt)
        stubEarliestInCycleReadyForActionsAt(null, windowStart = windowStart)

        assertThat(resolver.deadlineFor(session, brandToken)).isEqualTo(storedDeadline(storedDeadlineAt))
    }

    @Test
    fun `derives the deadline from the earliest stamp when the open cycle has no stored deadline`() {
        stubOpenCycle(program = MSRP_ENFORCEMENT, actionDeadlineAt = null)
        stubEarliestReadyForActionsAtInLookback(EARLIEST_READY_FOR_ACTIONS_AT)

        assertThat(resolver.deadlineFor(session, brandToken)).isEqualTo(derivedDeadline())
    }

    @Test
    fun `derives the deadline from the earliest stamp when the brand has no open cycle`() {
        stubNoOpenCycle()
        stubEarliestReadyForActionsAtInLookback(EARLIEST_READY_FOR_ACTIONS_AT)

        assertThat(resolver.deadlineFor(session, brandToken)).isEqualTo(derivedDeadline())
    }

    @ParameterizedTest
    @EnumSource(
        value = PricingProgram::class,
        names = ["MSRP_ENFORCEMENT", "AMAZON_ENFORCEMENT"],
        mode = EnumSource.Mode.EXCLUDE,
    )
    fun `ignores the stored deadline of an open cycle from another program`(program: PricingProgram) {
        stubOpenCycle(program = program, actionDeadlineAt = STORED_DEADLINE_AT)
        stubEarliestReadyForActionsAtInLookback(EARLIEST_READY_FOR_ACTIONS_AT)

        assertThat(resolver.deadlineFor(session, brandToken)).isEqualTo(derivedDeadline())
    }

    @Test
    fun `returns null when there is no stored deadline and no stamped issue`() {
        stubNoOpenCycle()
        stubEarliestReadyForActionsAtInLookback(null)

        assertThat(resolver.deadlineFor(session, brandToken)).isNull()
    }

    @ParameterizedTest
    @EnumSource(value = PricingProgram::class, names = ["MSRP_ENFORCEMENT", "AMAZON_ENFORCEMENT"])
    fun `deadlines by brand take the stored deadline when it ends after the in-cycle issues' own window`(
        program: PricingProgram,
    ) {
        val windowStart = clock.currentDateTime()
        val storedDeadlineAt = windowStart.plusDays(RESOLUTION_DEADLINE_DAYS + 7)
        stubOpenCyclesByBrandToken(
            requestedBrandTokens = setOf(brandToken),
            openCycles = mapOf(brandToken to openCycle(program = program, actionDeadlineAt = storedDeadlineAt)),
        )
        stubReadyForActionsAtsByBrandToken(
            brandTokens = setOf(brandToken),
            capturedAtCutoff = null,
            readyForActionsAtsByBrandToken = mapOf(brandToken to listOf(windowStart)),
        )

        assertThat(resolver.deadlinesByBrandToken(session, setOf(brandToken)))
            .containsOnly(entry(brandToken, storedDeadline(storedDeadlineAt)))
    }

    @Test
    fun `deadlines by brand floor a stored deadline at the earliest in-cycle issue's own window`() {
        val windowStart = clock.currentDateTime()
        stubOpenCyclesByBrandToken(
            requestedBrandTokens = setOf(brandToken),
            openCycles = mapOf(
                brandToken to openCycle(program = MSRP_ENFORCEMENT, actionDeadlineAt = windowStart.plusDays(3)),
            ),
        )
        stubReadyForActionsAtsByBrandToken(
            brandTokens = setOf(brandToken),
            capturedAtCutoff = null,
            readyForActionsAtsByBrandToken = mapOf(brandToken to listOf(windowStart.minusDays(30), windowStart)),
        )

        assertThat(resolver.deadlinesByBrandToken(session, setOf(brandToken)))
            .containsOnly(entry(brandToken, storedDeadline(windowStart.plusDays(RESOLUTION_DEADLINE_DAYS))))
    }

    @Test
    fun `deadlines by brand derive the rest from the earliest stamp and leave out brands without one`() {
        val brandWithOpenCycleWithoutDeadline = Token.generate<BRAND>()
        val brandWithoutOpenCycle = Token.generate<BRAND>()
        val brandWithWspCycle = Token.generate<BRAND>()
        val brandWithoutStampedIssue = Token.generate<BRAND>()
        val requestedBrandTokens = setOf(
            brandToken,
            brandWithOpenCycleWithoutDeadline,
            brandWithoutOpenCycle,
            brandWithWspCycle,
            brandWithoutStampedIssue,
        )
        stubOpenCyclesByBrandToken(
            requestedBrandTokens = requestedBrandTokens,
            openCycles = mapOf(
                brandToken to openCycle(program = MSRP_ENFORCEMENT, actionDeadlineAt = STORED_DEADLINE_AT),
                brandWithOpenCycleWithoutDeadline to openCycle(
                    program = MSRP_ENFORCEMENT,
                    actionDeadlineAt = null,
                    cycleBrandToken = brandWithOpenCycleWithoutDeadline,
                ),
                brandWithWspCycle to openCycle(
                    program = WSP_ENFORCEMENT,
                    actionDeadlineAt = STORED_DEADLINE_AT,
                    cycleBrandToken = brandWithWspCycle,
                ),
            ),
        )
        stubReadyForActionsAtsByBrandToken(
            brandTokens = setOf(brandToken),
            capturedAtCutoff = null,
            readyForActionsAtsByBrandToken = mapOf(),
        )
        stubReadyForActionsAtsByBrandToken(
            brandTokens = requestedBrandTokens - brandToken,
            capturedAtCutoff = lookbackCutoff(),
            readyForActionsAtsByBrandToken = mapOf(
                brandWithOpenCycleWithoutDeadline to listOf(EARLIEST_READY_FOR_ACTIONS_AT),
                brandWithoutOpenCycle to listOf(
                    EARLIEST_READY_FOR_ACTIONS_AT.plusDays(2),
                    EARLIEST_READY_FOR_ACTIONS_AT,
                ),
                brandWithWspCycle to listOf(EARLIEST_READY_FOR_ACTIONS_AT),
            ),
        )

        assertThat(resolver.deadlinesByBrandToken(session, requestedBrandTokens)).containsOnly(
            entry(brandToken, storedDeadline(STORED_DEADLINE_AT)),
            entry(brandWithOpenCycleWithoutDeadline, derivedDeadline()),
            entry(brandWithoutOpenCycle, derivedDeadline()),
            entry(brandWithWspCycle, derivedDeadline()),
        )
    }

    @Test
    fun `deadlines by brand are empty without reading cycles when no brand is requested`() {
        assertThat(resolver.deadlinesByBrandToken(session, setOf())).isEmpty()
    }

    @Test
    fun `deadlines by brand derive every deadline without reading cycles when stored deadlines are disabled`() {
        disableStoredDeadlines()
        val otherBrandToken = Token.generate<BRAND>()
        val requestedBrandTokens = setOf(brandToken, otherBrandToken)
        stubReadyForActionsAtsByBrandToken(
            brandTokens = requestedBrandTokens,
            capturedAtCutoff = lookbackCutoff(),
            readyForActionsAtsByBrandToken = mapOf(
                brandToken to listOf(EARLIEST_READY_FOR_ACTIONS_AT),
                otherBrandToken to listOf(EARLIEST_READY_FOR_ACTIONS_AT),
            ),
        )

        assertThat(resolver.deadlinesByBrandToken(session, requestedBrandTokens)).containsOnly(
            entry(brandToken, derivedDeadline()),
            entry(otherBrandToken, derivedDeadline()),
        )
    }

    @ParameterizedTest
    @EnumSource(value = PricingProgram::class, names = ["MSRP_ENFORCEMENT", "AMAZON_ENFORCEMENT"])
    fun `issue deadlines carry the open MSRP or Amazon cycle`(program: PricingProgram) {
        val openCycle = stubOpenCycle(program = program, actionDeadlineAt = STORED_DEADLINE_AT)

        assertThat(resolver.issueDeadlinesFor(session, brandToken)).isEqualTo(issueDeadlines(openCycle))
    }

    @ParameterizedTest
    @EnumSource(
        value = PricingProgram::class,
        names = ["MSRP_ENFORCEMENT", "AMAZON_ENFORCEMENT"],
        mode = EnumSource.Mode.EXCLUDE,
    )
    fun `issue deadlines ignore an open cycle from another program`(program: PricingProgram) {
        stubOpenCycle(program = program, actionDeadlineAt = STORED_DEADLINE_AT)

        assertThat(resolver.issueDeadlinesFor(session, brandToken)).isEqualTo(issueDeadlines(openCycle = null))
    }

    @Test
    fun `issue deadlines by brand cover every requested brand and keep only MSRP or Amazon cycles`() {
        val brandWithoutOpenCycle = Token.generate<BRAND>()
        val brandWithWspCycle = Token.generate<BRAND>()
        val msrpCycle = openCycle(program = MSRP_ENFORCEMENT, actionDeadlineAt = STORED_DEADLINE_AT)
        val wspCycle = openCycle(
            program = WSP_ENFORCEMENT,
            actionDeadlineAt = STORED_DEADLINE_AT,
            cycleBrandToken = brandWithWspCycle,
        )
        val requestedBrandTokens = setOf(brandToken, brandWithoutOpenCycle, brandWithWspCycle)
        every {
            brandPricingIssuesCycleService.getOpenCyclesByBrandTokens(session, requestedBrandTokens)
        } returns mapOf(brandToken to msrpCycle, brandWithWspCycle to wspCycle)

        assertThat(resolver.issueDeadlinesByBrandToken(session, requestedBrandTokens)).containsOnly(
            entry(brandToken, issueDeadlines(msrpCycle)),
            entry(brandWithoutOpenCycle, issueDeadlines(openCycle = null)),
            entry(brandWithWspCycle, issueDeadlines(openCycle = null)),
        )
    }

    @Test
    fun `issue deadlines by brand are empty without reading cycles when no brand is requested`() {
        assertThat(resolver.issueDeadlinesByBrandToken(session, setOf())).isEmpty()
    }

    @Test
    fun `derives the deadline without reading the open cycle when stored deadlines are disabled`() {
        disableStoredDeadlines()
        stubEarliestReadyForActionsAtInLookback(EARLIEST_READY_FOR_ACTIONS_AT)

        assertThat(resolver.deadlineFor(session, brandToken)).isEqualTo(derivedDeadline())
    }

    @ParameterizedTest
    @EnumSource(value = PricingProgram::class, names = ["MSRP_ENFORCEMENT", "AMAZON_ENFORCEMENT"])
    fun `issue scope adds the open MSRP or Amazon cycle's issues when it has a stored deadline`(
        program: PricingProgram,
    ) {
        val openCycle = stubOpenCycle(program = program, actionDeadlineAt = STORED_DEADLINE_AT)

        assertThat(resolver.issueScopeFor(session, brandToken)).isEqualTo(
            MsrpEnforcementIssueScope(capturedAtCutoff = lookbackCutoff(), openCycleWindowStart = openCycle.windowStart),
        )
    }

    @Test
    fun `issue scope is the lookback alone when the open cycle has no stored deadline`() {
        stubOpenCycle(program = MSRP_ENFORCEMENT, actionDeadlineAt = null)

        assertThat(resolver.issueScopeFor(session, brandToken))
            .isEqualTo(MsrpEnforcementIssueScope(capturedAtCutoff = lookbackCutoff(), openCycleWindowStart = null))
    }

    @Test
    fun `issue scope is the lookback alone without reading the open cycle when stored deadlines are disabled`() {
        disableStoredDeadlines()

        assertThat(resolver.issueScopeFor(session, brandToken))
            .isEqualTo(MsrpEnforcementIssueScope(capturedAtCutoff = lookbackCutoff(), openCycleWindowStart = null))
    }

    @Test
    fun `open cycle window starts cover the open MSRP and Amazon cycles that have a stored deadline`() {
        val amazonBrandToken = Token.generate<BRAND>()
        val msrpWindowStart = clock.currentDateTime().minusDays(5)
        val amazonWindowStart = clock.currentDateTime().minusDays(3)
        every {
            brandPricingIssuesCycleService.getOpenCycleWindowStartsWithActionDeadline(
                session = session,
                programs = setOf(MSRP_ENFORCEMENT, AMAZON_ENFORCEMENT),
            )
        } returns mapOf(brandToken to msrpWindowStart, amazonBrandToken to amazonWindowStart)

        assertThat(resolver.openCycleWindowStartsByBrandToken(session)).containsOnly(
            entry(brandToken, msrpWindowStart),
            entry(amazonBrandToken, amazonWindowStart),
        )
    }

    @Test
    fun `open cycle window starts are empty without reading cycles when stored deadlines are disabled`() {
        disableStoredDeadlines()

        assertThat(resolver.openCycleWindowStartsByBrandToken(session)).isEmpty()
    }

    @Test
    fun `issue deadlines carry no cycle without reading it when stored deadlines are disabled`() {
        disableStoredDeadlines()

        assertThat(resolver.issueDeadlinesFor(session, brandToken)).isEqualTo(issueDeadlines(openCycle = null))
    }

    @Test
    fun `issue deadlines by brand carry no cycle without reading cycles when stored deadlines are disabled`() {
        disableStoredDeadlines()
        val otherBrandToken = Token.generate<BRAND>()

        assertThat(resolver.issueDeadlinesByBrandToken(session, setOf(brandToken, otherBrandToken))).containsOnly(
            entry(brandToken, issueDeadlines(openCycle = null)),
            entry(otherBrandToken, issueDeadlines(openCycle = null)),
        )
    }

    @Test
    fun `the past-deadline cutoff is now minus the resolution window`() {
        val now = clock.currentDateTime()

        assertThat(resolver.readyForActionsPastDeadlineCutoff(now)).isEqualTo(now.minusDays(RESOLUTION_DEADLINE_DAYS))
    }

    private fun storedDeadline(deadlineAt: DateTime): MsrpEnforcementDeadline = MsrpEnforcementDeadline(
        deadlineAt = deadlineAt,
        source = STORED,
        openCycleWindowStart = clock.currentDateTime(),
    )

    private fun derivedDeadline(): MsrpEnforcementDeadline = MsrpEnforcementDeadline(
        deadlineAt = EARLIEST_READY_FOR_ACTIONS_AT.plusDays(RESOLUTION_DEADLINE_DAYS),
        source = DERIVED,
        openCycleWindowStart = null,
    )

    private fun lookbackCutoff(): DateTime = clock.currentDateTime().minusDays(LOOKBACK_DAYS)

    private fun issueDeadlines(openCycle: BrandPricingIssueCycle?): MsrpEnforcementIssueDeadlines =
        MsrpEnforcementIssueDeadlines(
            openEnforcementCycle = openCycle,
            resolutionDeadlineDays = RESOLUTION_DEADLINE_DAYS,
        )

    private fun stubOpenCycle(program: PricingProgram, actionDeadlineAt: DateTime?): BrandPricingIssueCycle {
        val openCycle = openCycle(program = program, actionDeadlineAt = actionDeadlineAt)
        every { brandPricingIssuesCycleService.getOpenCycle(session, brandToken) } returns openCycle
        return openCycle
    }

    private fun openCycle(
        program: PricingProgram,
        actionDeadlineAt: DateTime?,
        cycleBrandToken: Token<BRAND> = brandToken,
    ): BrandPricingIssueCycle = BrandPricingIssueCycle(
        token = Token.generate<BRAND_PRICING_ISSUE_CYCLE>(),
        brandToken = cycleBrandToken,
        program = program,
        windowStart = clock.currentDateTime(),
        windowEnd = null,
        closeReason = null,
        cooldownStartsAt = null,
        actionDeadlineAt = actionDeadlineAt,
        countAsViolation = false,
    )

    private fun stubNoOpenCycle() {
        every { brandPricingIssuesCycleService.getOpenCycle(session, brandToken) } returns null
    }

    private fun stubOpenCyclesByBrandToken(
        requestedBrandTokens: Set<Token<BRAND>>,
        openCycles: Map<Token<BRAND>, BrandPricingIssueCycle>,
    ) {
        every {
            brandPricingIssuesCycleService.getOpenCyclesByBrandTokens(session, requestedBrandTokens)
        } returns openCycles
    }

    private fun stubReadyForActionsAtsByBrandToken(
        brandTokens: Set<Token<BRAND>>,
        capturedAtCutoff: DateTime?,
        readyForActionsAtsByBrandToken: Map<Token<BRAND>, List<DateTime>>,
    ) {
        every {
            ProductUniverseProductOptionPriceQueries.findDistinctPendingReadyForActionsAtByBrandTokens(
                session = session,
                brandTokens = brandTokens,
                capturedAtCutoff = capturedAtCutoff,
            )
        } returns readyForActionsAtsByBrandToken
    }

    private fun stubEarliestInCycleReadyForActionsAt(readyForActionsAt: DateTime?, windowStart: DateTime) {
        stubEarliestReadyForActionsAt(
            readyForActionsAt = readyForActionsAt,
            capturedAtCutoff = null,
            readyForActionsAtFrom = windowStart,
        )
    }

    private fun stubEarliestReadyForActionsAtInLookback(readyForActionsAt: DateTime?) {
        stubEarliestReadyForActionsAt(
            readyForActionsAt = readyForActionsAt,
            capturedAtCutoff = lookbackCutoff(),
            readyForActionsAtFrom = null,
        )
    }

    private fun stubEarliestReadyForActionsAt(
        readyForActionsAt: DateTime?,
        capturedAtCutoff: DateTime?,
        readyForActionsAtFrom: DateTime?,
    ) {
        every {
            ProductUniverseProductOptionPriceQueries.findMinReadyForActionsAtAmongPendingByBrandToken(
                session = session,
                brandToken = brandToken,
                capturedAtCutoff = capturedAtCutoff,
                readyForActionsAtFrom = readyForActionsAtFrom,
            )
        } returns readyForActionsAt
    }

    private fun disableStoredDeadlines() {
        every { settings.get(MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013) } returns false
    }
}
