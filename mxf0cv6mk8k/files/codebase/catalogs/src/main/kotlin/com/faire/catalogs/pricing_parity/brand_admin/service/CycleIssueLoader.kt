package com.faire.catalogs.pricing_parity.brand_admin.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.price_violation.DbCatalogProductOptionPriceViolation
import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.ProductOptionPriceViolationQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseCycleIssueQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseCycleIssueQueries.CycleIssueRow
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseCycleIssueQueries.CycleIssueRowFilter
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleIssueMembership
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleMembershipWindow
import com.faire.catalogs.pricing_parity.issue_cycle.service.MsrpCycleIssueCandidate
import com.faire.catalogs.pricing_parity.issue_cycle.service.MsrpCycleIssueScope
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRICING_ISSUE_CYCLE
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.pricing_parity.admin.CycleIssueCounts
import com.faire.proto.pricing_parity.admin.StatusCount

private const val CYCLE_ISSUE_MAX_RESULTS = 10_000

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/** One issue of a brand pricing issue cycle, with its status mapped onto the admin tab's status scheme. */
internal sealed interface ListedCycleIssue {
    val productToken: Token<PRODUCT>
    val productOptionToken: Token<PRODUCT_OPTION>
    val issueTokenId: String
    val resolved: ResolvedCycleIssueStatus

    data class Msrp(val row: CycleIssueRow) : ListedCycleIssue {
        override val productToken = row.productToken
        override val productOptionToken = row.productOptionToken
        override val issueTokenId = row.token.id
        override val resolved = CycleIssueStatusResolver.forMsrp(row.status)
    }

    data class Wsp(val violation: DbCatalogProductOptionPriceViolation) : ListedCycleIssue {
        override val productToken = violation.productToken
        override val productOptionToken = violation.productOptionToken
        override val issueTokenId = violation.token.id
        override val resolved = CycleIssueStatusResolver.forWsp(violation.violationState, violation.resolutionType)
    }
}

/** A cycle's issues, with the WSP audit they come from for a WSP cycle. */
internal data class LoadedCycleIssues(
    val wspAuditToken: Token<PRICING_VIOLATION_AUDIT>?,
    val issues: List<ListedCycleIssue>,
)

/** A cycle's issue counts, with the WSP audit its issues come from for a WSP cycle. */
internal data class CountedCycleIssues(
    val wspAuditToken: Token<PRICING_VIOLATION_AUDIT>?,
    val counts: CycleIssueCounts,
)

/**
 * Loads one brand pricing issue cycle's issues, as [CycleIssueMembership] decides, so the issues list and the cycle's
 * issue counts agree. [load] returns the issues; a cycle with more than [CYCLE_ISSUE_MAX_RESULTS] candidate issues
 * loads partially and is logged. [countIssues] counts them in SQL without loading any, for callers that need only the
 * counts.
 */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object CycleIssueLoader {
    fun load(session: ReadSession, dbCycle: DbBrandPricingIssueCycle): LoadedCycleIssues {
        val cycle = dbCycle.toMembershipWindow()
        val wspAuditToken = CycleIssueMembership.wspAuditToken(cycle)
        return LoadedCycleIssues(wspAuditToken, loadIssues(session, dbCycle.token, cycle, wspAuditToken))
    }

    fun countIssues(session: ReadSession, dbCycle: DbBrandPricingIssueCycle): CountedCycleIssues {
        val cycle = dbCycle.toMembershipWindow()
        val wspAuditToken = CycleIssueMembership.wspAuditToken(cycle)
        return CountedCycleIssues(wspAuditToken, countIssues(session, cycle, wspAuditToken))
    }

    fun counts(issues: List<ListedCycleIssue>): CycleIssueCounts = issues.map { it.resolved to 1L }.toCounts()

    fun msrpRowFilter(session: ReadSession, dbCycle: DbBrandPricingIssueCycle): CycleIssueRowFilter? =
        msrpRowFilter(dbCycle.toMembershipWindow())

    private fun countIssues(
        session: ReadSession,
        cycle: CycleMembershipWindow,
        wspAuditToken: Token<PRICING_VIOLATION_AUDIT>?,
    ): CycleIssueCounts {
        if (wspAuditToken != null) {
            return ProductOptionPriceViolationQueries
                .countByStateAndResolutionTypeForPricingViolationAuditToken(session, wspAuditToken)
                .map { CycleIssueStatusResolver.forWsp(it.violationState, it.resolutionType) to it.count }
                .toCounts()
        }
        val filter = msrpRowFilter(cycle) ?: return counts(listOf())
        return ProductUniverseCycleIssueQueries.countCycleIssuesByStatus(session, filter)
            .map { (status, count) -> CycleIssueStatusResolver.forMsrp(status) to count }
            .toCounts()
    }

    private fun loadIssues(
        session: ReadSession,
        cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>,
        cycle: CycleMembershipWindow,
        wspAuditToken: Token<PRICING_VIOLATION_AUDIT>?,
    ): List<ListedCycleIssue> {
        if (wspAuditToken != null) {
            val violations = ProductOptionPriceViolationQueries.findByPricingViolationAuditToken(
                session,
                wspAuditToken,
                CYCLE_ISSUE_MAX_RESULTS,
            )
            warnIfCapped(cycleToken, violations.size)
            return violations.map { ListedCycleIssue.Wsp(it) }
        }

        val filter = msrpRowFilter(cycle) ?: return listOf()
        val rows = ProductUniverseCycleIssueQueries.findCycleIssueRowsByBrandToken(
            session = session,
            filter = filter,
            maxResults = CYCLE_ISSUE_MAX_RESULTS,
        )
        warnIfCapped(cycleToken, rows.size)
        return rows
            .filter { CycleIssueMembership.includes(cycle, it.toCandidate(cycle.brandToken)) }
            .map { ListedCycleIssue.Msrp(it) }
    }

    private fun msrpRowFilter(cycle: CycleMembershipWindow): CycleIssueRowFilter? {
        val filter = CycleIssueMembership.msrpIssueFilter(cycle.program) ?: return null
        val scope = CycleIssueMembership.msrpScope(cycle)
        val capturedAt = scope as? MsrpCycleIssueScope.CapturedAt
        val readyForActionsAt = scope as? MsrpCycleIssueScope.ReadyForActionsAt
        return CycleIssueRowFilter(
            brandToken = cycle.brandToken,
            issueType = filter.issueType,
            isAmazonSource = filter.isAmazonSource,
            isEgregious = filter.isEgregious,
            capturedAtOnOrAfter = capturedAt?.onOrAfter,
            capturedAtOnOrBefore = capturedAt?.onOrBefore,
            readyForActionsAtOnOrAfter = readyForActionsAt?.onOrAfter,
            readyForActionsAtOnOrBefore = readyForActionsAt?.onOrBefore,
        )
    }

    private fun List<Pair<ResolvedCycleIssueStatus, Long>>.toCounts(): CycleIssueCounts = CycleIssueCounts(
        totalCount = sumOf { (_, count) -> count },
        openCount = filter { (resolved, _) -> resolved.isOpen }.sumOf { (_, count) -> count },
        countsByStatus = groupBy({ (resolved, _) -> resolved.status }, { (_, count) -> count })
            .entries
            .sortedBy { it.key.value }
            .map { (status, counts) -> StatusCount(status = status, count = counts.sum()) },
    )

    private fun warnIfCapped(cycleToken: Token<BRAND_PRICING_ISSUE_CYCLE>, loaded: Int) {
        if (loaded < CYCLE_ISSUE_MAX_RESULTS) return
        logger.warn(
            "Pricing issue cycle has more issues than the admin tab loads; using a partial set",
            mapOf("cycleToken" to cycleToken.id, "maxResults" to CYCLE_ISSUE_MAX_RESULTS),
        )
    }

    private fun DbBrandPricingIssueCycle.toMembershipWindow(): CycleMembershipWindow = CycleMembershipWindow(
        brandToken = brandToken,
        program = program,
        windowStart = windowStart,
        windowEnd = windowEnd,
        firstCaptureAt = firstCaptureAt,
        lastCaptureAt = lastCaptureAt,
        sourceAuditToken = sourceAuditToken?.toToken(),
    )

    private fun CycleIssueRow.toCandidate(brandToken: Token<BRAND>): MsrpCycleIssueCandidate = MsrpCycleIssueCandidate(
        brandToken = brandToken,
        issueType = issueType,
        source = source,
        isEgregious = isEgregious,
        capturedAt = capturedAt,
        readyForActionsAt = readyForActionsAt,
    )
}
