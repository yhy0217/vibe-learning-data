package com.faire.catalogs.pricing_parity.enforcement.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.MsrpEnforcementIssueScope
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineSource.DERIVED
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineSource.STORED
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycle
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssuesCycleService
import com.faire.catalogs.pricing_parity.issue_cycle.service.hasActionDeadline
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpEnforcementDeadlineResolver @Inject constructor(
    private val clock: Clock,
    private val settings: Settings,
    private val brandPricingIssuesCycleService: BrandPricingIssuesCycleService,
) {
    fun deadlineFor(session: ReadSession, brandToken: Token<BRAND>): MsrpEnforcementDeadline? =
        selectDeadline(openCycle = findOpenEnforcementCycle(session, brandToken)) { openCycleWindowStart ->
            findEarliestPendingReadyForActionsAt(session, brandToken, openCycleWindowStart)
        }

    fun deadlinesByBrandToken(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, MsrpEnforcementDeadline> {
        if (brandTokens.isEmpty()) return mapOf()

        val openCyclesByBrandToken = findOpenEnforcementCyclesByBrandToken(session, brandTokens)
        val brandTokensWithStoredDeadline = openCyclesByBrandToken.filterValues { it.actionDeadlineAt != null }.keys
        val readyForActionsAtsByBrandToken =
            ProductUniverseProductOptionPriceQueries.findDistinctPendingReadyForActionsAtByBrandTokens(
                session = session,
                brandTokens = brandTokens - brandTokensWithStoredDeadline,
                capturedAtCutoff = capturedAtCutoff(),
            ) + ProductUniverseProductOptionPriceQueries.findDistinctPendingReadyForActionsAtByBrandTokens(
                session = session,
                brandTokens = brandTokensWithStoredDeadline,
                capturedAtCutoff = null,
            )
        return brandTokens.mapNotNull { brandToken ->
            val readyForActionsAts = readyForActionsAtsByBrandToken[brandToken].orEmpty()
            selectDeadline(openCycle = openCyclesByBrandToken[brandToken]) { openCycleWindowStart ->
                readyForActionsAts.filter { openCycleWindowStart == null || !it.isBefore(openCycleWindowStart) }
                    .minOrNull()
            }?.let { brandToken to it }
        }.toMap()
    }

    fun issueDeadlinesFor(session: ReadSession, brandToken: Token<BRAND>): MsrpEnforcementIssueDeadlines =
        MsrpEnforcementIssueDeadlines(
            openEnforcementCycle = findOpenEnforcementCycle(session, brandToken),
            resolutionDeadlineDays = resolutionDeadlineDays(),
        )

    /**
     * Issue deadlines as they stood at [at]: stored deadlines come from the brand's action-deadline cycle whose
     * window covered [at], even if it has closed since (an approved appeal closes it), instead of only the open
     * cycle. The resolution deadline days are still today's setting.
     */
    fun issueDeadlinesAt(session: ReadSession, brandToken: Token<BRAND>, at: DateTime): MsrpEnforcementIssueDeadlines =
        MsrpEnforcementIssueDeadlines(
            openEnforcementCycle = findEnforcementCycleCovering(session, brandToken, at),
            resolutionDeadlineDays = resolutionDeadlineDays(),
        )

    fun issueDeadlinesByBrandToken(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, MsrpEnforcementIssueDeadlines> {
        if (brandTokens.isEmpty()) return mapOf()

        val openCyclesByBrandToken = findOpenEnforcementCyclesByBrandToken(session, brandTokens)
        val resolutionDeadlineDays = resolutionDeadlineDays()
        return brandTokens.associateWith { brandToken ->
            MsrpEnforcementIssueDeadlines(
                openEnforcementCycle = openCyclesByBrandToken[brandToken],
                resolutionDeadlineDays = resolutionDeadlineDays,
            )
        }
    }

    fun issueScopeFor(session: ReadSession, brandToken: Token<BRAND>): MsrpEnforcementIssueScope =
        issueDeadlinesFor(session, brandToken).issueScope(capturedAtCutoff())

    fun openCycleWindowStartsByBrandToken(session: ReadSession): Map<Token<BRAND>, DateTime> {
        if (!isStoredDeadlineReadEnabled()) return mapOf()
        return brandPricingIssuesCycleService.getOpenCycleWindowStartsWithActionDeadline(
            session = session,
            programs = ACTION_DEADLINE_PROGRAMS,
        )
    }

    fun readyForActionsPastDeadlineCutoff(now: DateTime): DateTime = now.minusDays(resolutionDeadlineDays())

    fun isStoredDeadlineReadEnabled(): Boolean = settings.get(MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013)

    private fun findOpenEnforcementCycle(session: ReadSession, brandToken: Token<BRAND>): BrandPricingIssueCycle? {
        if (!isStoredDeadlineReadEnabled()) return null
        return brandPricingIssuesCycleService.getOpenCycle(session, brandToken)
            ?.takeIf { it.program.hasActionDeadline() }
    }

    private fun findEnforcementCycleCovering(
        session: ReadSession,
        brandToken: Token<BRAND>,
        at: DateTime,
    ): BrandPricingIssueCycle? {
        if (!isStoredDeadlineReadEnabled()) return null
        val history = brandPricingIssuesCycleService.getHistory(session, brandToken)
        return (listOfNotNull(history.current) + history.past)
            .filter { cycle ->
                val windowEnd = cycle.windowEnd
                cycle.program.hasActionDeadline() &&
                    !at.isBefore(cycle.windowStart) &&
                    (windowEnd == null || !at.isAfter(windowEnd))
            }
            .maxByOrNull { it.windowStart }
    }

    private fun findOpenEnforcementCyclesByBrandToken(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, BrandPricingIssueCycle> {
        if (!isStoredDeadlineReadEnabled()) return mapOf()
        return brandPricingIssuesCycleService.getOpenCyclesByBrandTokens(session, brandTokens)
            .filterValues { it.program.hasActionDeadline() }
    }

    private fun findEarliestPendingReadyForActionsAt(
        session: ReadSession,
        brandToken: Token<BRAND>,
        openCycleWindowStart: DateTime?,
    ): DateTime? = ProductUniverseProductOptionPriceQueries.findMinReadyForActionsAtAmongPendingByBrandToken(
        session = session,
        brandToken = brandToken,
        capturedAtCutoff = if (openCycleWindowStart == null) capturedAtCutoff() else null,
        readyForActionsAtFrom = openCycleWindowStart,
    )

    private fun selectDeadline(
        openCycle: BrandPricingIssueCycle?,
        findEarliestReadyForActionsAt: (openCycleWindowStart: DateTime?) -> DateTime?,
    ): MsrpEnforcementDeadline? {
        val storedDeadlineAt = openCycle?.actionDeadlineAt
        if (openCycle != null && storedDeadlineAt != null) {
            val deadlineAt = MsrpEnforcementIssueDeadlines(
                openEnforcementCycle = openCycle,
                resolutionDeadlineDays = resolutionDeadlineDays(),
            ).deadlineOf(findEarliestReadyForActionsAt(openCycle.windowStart)) ?: storedDeadlineAt
            return MsrpEnforcementDeadline(
                deadlineAt = deadlineAt,
                source = STORED,
                openCycleWindowStart = openCycle.windowStart,
            )
        }

        val earliestReadyForActionsAt = findEarliestReadyForActionsAt(null) ?: return null
        return MsrpEnforcementDeadline(
            deadlineAt = earliestReadyForActionsAt.plusDays(resolutionDeadlineDays()),
            source = DERIVED,
            openCycleWindowStart = null,
        )
    }

    private fun capturedAtCutoff(): DateTime =
        clock.currentDateTime().minusDays(settings.get(PENDING_PRICE_LOOKBACK_DAYS).toInt())

    private fun resolutionDeadlineDays(): Int = settings.get(EGREGIOUS_RESOLUTION_DEADLINE_DAYS).toInt()
}

private val ACTION_DEADLINE_PROGRAMS: Set<PricingProgram> =
    PricingProgram.entries.filterTo(mutableSetOf()) { it.hasActionDeadline() }
