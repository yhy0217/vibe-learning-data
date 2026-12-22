package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.INITIAL_REVIEW_SELECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.SKIPPED_ANOTHER_ENFORCEMENT_FLOW_ACTIVE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.SKIPPED_AUDIT_IN_PROGRESS
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.SKIPPED_BRAND_DOWNRANKED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.SKIPPED_BRAND_NOT_IN_MSRP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.SKIPPED_NEWER_PRICE_AVAILABLE
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus.SKIPPED_POST_REVIEW_COOL_OFF
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.APPEALED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.PENDING
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REJECTED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.RESOLVED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import org.joda.time.DateTime

private val SKIPPED_REVIEW_STATUSES = setOf(
    INITIAL_REVIEW_SELECTED,
    SKIPPED_ANOTHER_ENFORCEMENT_FLOW_ACTIVE,
    SKIPPED_AUDIT_IN_PROGRESS,
    SKIPPED_POST_REVIEW_COOL_OFF,
    SKIPPED_NEWER_PRICE_AVAILABLE,
    SKIPPED_BRAND_NOT_IN_MSRP_ENFORCEMENT,
    SKIPPED_BRAND_DOWNRANKED,
)
private val UNRESOLVED_ISSUE_STATUSES = setOf(PENDING, APPEALED)
private val REMEDIATED_ISSUE_STATUSES = setOf(RESOLVED, REJECTED)

internal data class BrandPricingIssueCycleRefreshInput(
    val history: CycleHistorySnapshot,
    val wsp: WholesalePriceAuditSnapshot?,
    val msrpMispricing: MsrpMispricingSnapshot?,
    val catalogProductCount: Int,
    val policy: CyclePolicy,
)

internal data class CycleHistorySnapshot(
    val openCycle: OpenCycleSnapshot?,
    val lastClosedWindowEnd: DateTime?,
    val lastClosedWspSourceAuditToken: String?,
)

internal data class OpenCycleSnapshot(
    val program: PricingProgram,
    val windowStart: DateTime,
    val countAsViolation: Boolean,
    val sourceAuditToken: String?,
    val actionDeadlineAt: DateTime?,
)

internal data class WholesalePriceAuditSnapshot(
    val auditToken: String,
    val isBrandFacing: Boolean,
    val deadlineAt: DateTime?,
    val brandOutreachSentAt: DateTime?,
    val createdAt: DateTime,
    val firstIngestion: DateTime?,
    val lastIngestion: DateTime?,
    val violationProductCount: Int,
    val remediatedCount: Int,
    val unresolvedCount: Int,
    val lastRemediatedAt: DateTime?,
    val appeal: AppealDecisionSnapshot?,
)

internal data class MsrpMispricingSnapshot(
    val issues: List<MsrpMispricingIssueSnapshot>,
    val msrpAppeal: AppealDecisionSnapshot?,
    val msrpSourceAuditToken: String?,
)

internal data class MsrpMispricingIssueSnapshot(
    val productToken: Token<PRODUCT>,
    val source: ProductUniverseProductOptionPriceSource,
    val issueType: ProductUniverseProductOptionPriceIssueType,
    val isEgregious: Boolean,
    val status: ProductUniverseProductOptionPriceStatus,
    val reviewStatus: ProductUniverseProductOptionPriceReviewStatus?,
    val capturedAt: DateTime,
    val readyForActionsAt: DateTime?,
    val statusChangedAt: DateTime?,
) {
    val isReviewed: Boolean
        get() = status != REVIEW_REQUIRED && reviewStatus !in SKIPPED_REVIEW_STATUSES

    val isUnresolved: Boolean
        get() = status in UNRESOLVED_ISSUE_STATUSES

    val isRemediated: Boolean
        get() = status in REMEDIATED_ISSUE_STATUSES

    val isBrandFacing: Boolean
        get() = isReviewed && (readyForActionsAt != null || isUnresolved || isRemediated)

    val passStartedAt: DateTime
        get() = readyForActionsAt ?: capturedAt
}

internal data class AppealDecisionSnapshot(
    val isOpen: Boolean,
    val approved: Boolean?,
    val decidedAt: DateTime?,
    val submittedAt: DateTime,
) {
    fun isInCycle(windowStart: DateTime): Boolean = !submittedAt.isBefore(windowStart)
}

internal data class CyclePolicy(
    val resolutionDeadlineDays: Int,
    val isStoredDeadlineReadEnabled: Boolean,
)
