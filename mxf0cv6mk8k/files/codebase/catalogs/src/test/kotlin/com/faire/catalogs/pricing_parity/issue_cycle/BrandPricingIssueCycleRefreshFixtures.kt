package com.faire.catalogs.pricing_parity.issue_cycle

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource.BRAND_WEBSITE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.pricing_parity.issue_cycle.service.AppealDecisionSnapshot
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandPricingIssueCycleRefreshInput
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleHistorySnapshot
import com.faire.catalogs.pricing_parity.issue_cycle.service.CyclePolicy
import com.faire.catalogs.pricing_parity.issue_cycle.service.MsrpMispricingIssueSnapshot
import com.faire.catalogs.pricing_parity.issue_cycle.service.MsrpMispricingSnapshot
import com.faire.catalogs.pricing_parity.issue_cycle.service.OpenCycleSnapshot
import com.faire.catalogs.pricing_parity.issue_cycle.service.WholesalePriceAuditSnapshot
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import org.joda.time.DateTime

internal object BrandPricingIssueCycleRefreshFixtures {
    val NOW: DateTime = DateTime.parse("2026-06-15T12:00:00Z")
    val WINDOW_START: DateTime = NOW.minusDays(5)
    val DEADLINE: DateTime = NOW.plusDays(9)
    const val RESOLUTION_DEADLINE_DAYS = 14
    const val CATALOG_PRODUCT_COUNT = 4
    const val WSP_AUDIT_TOKEN = "pva_currentaudit001"

    fun input(
        openCycle: OpenCycleSnapshot? = null,
        lastClosedWindowEnd: DateTime? = null,
        lastClosedWspSourceAuditToken: String? = null,
        wsp: WholesalePriceAuditSnapshot? = null,
        msrpMispricingIssues: List<MsrpMispricingIssueSnapshot> = listOf(),
        msrpAppeal: AppealDecisionSnapshot? = null,
        msrpSourceAuditToken: String? = null,
        catalogProductCount: Int = CATALOG_PRODUCT_COUNT,
        isStoredDeadlineReadEnabled: Boolean = true,
    ): BrandPricingIssueCycleRefreshInput {
        return BrandPricingIssueCycleRefreshInput(
            history = CycleHistorySnapshot(
                openCycle = openCycle,
                lastClosedWindowEnd = lastClosedWindowEnd,
                lastClosedWspSourceAuditToken = lastClosedWspSourceAuditToken,
            ),
            wsp = wsp,
            msrpMispricing = msrpMispricingIssues.takeIf { it.isNotEmpty() }?.let { issues ->
                MsrpMispricingSnapshot(
                    issues = issues,
                    msrpAppeal = msrpAppeal,
                    msrpSourceAuditToken = msrpSourceAuditToken,
                )
            },
            catalogProductCount = catalogProductCount,
            policy = CyclePolicy(
                resolutionDeadlineDays = RESOLUTION_DEADLINE_DAYS,
                isStoredDeadlineReadEnabled = isStoredDeadlineReadEnabled,
            ),
        )
    }

    fun openCycle(
        program: PricingProgram = MSRP_ENFORCEMENT,
        windowStart: DateTime = WINDOW_START,
        countAsViolation: Boolean = false,
        sourceAuditToken: String? = null,
        actionDeadlineAt: DateTime? = null,
    ): OpenCycleSnapshot {
        return OpenCycleSnapshot(
            program = program,
            windowStart = windowStart,
            countAsViolation = countAsViolation,
            sourceAuditToken = sourceAuditToken,
            actionDeadlineAt = actionDeadlineAt,
        )
    }

    fun msrpMispricingIssue(
        productToken: Token<PRODUCT> = Token.generate(),
        source: ProductUniverseProductOptionPriceSource = BRAND_WEBSITE,
        issueType: ProductUniverseProductOptionPriceIssueType = OVERPRICED,
        isEgregious: Boolean = true,
        status: ProductUniverseProductOptionPriceStatus = PENDING,
        reviewStatus: ProductUniverseProductOptionPriceReviewStatus? = null,
        capturedAt: DateTime = WINDOW_START.minusDays(1),
        readyForActionsAt: DateTime? = WINDOW_START,
        statusChangedAt: DateTime? = null,
    ): MsrpMispricingIssueSnapshot {
        return MsrpMispricingIssueSnapshot(
            productToken = productToken,
            source = source,
            issueType = issueType,
            isEgregious = isEgregious,
            status = status,
            reviewStatus = reviewStatus,
            capturedAt = capturedAt,
            readyForActionsAt = readyForActionsAt,
            statusChangedAt = statusChangedAt,
        )
    }

    fun wsp(
        appeal: AppealDecisionSnapshot? = null,
    ): WholesalePriceAuditSnapshot {
        return WholesalePriceAuditSnapshot(
            auditToken = WSP_AUDIT_TOKEN,
            isBrandFacing = true,
            deadlineAt = DEADLINE,
            brandOutreachSentAt = WINDOW_START,
            createdAt = WINDOW_START.minusDays(2),
            firstIngestion = WINDOW_START,
            lastIngestion = NOW,
            violationProductCount = 2,
            remediatedCount = 0,
            unresolvedCount = 2,
            lastRemediatedAt = null,
            appeal = appeal,
        )
    }
}
