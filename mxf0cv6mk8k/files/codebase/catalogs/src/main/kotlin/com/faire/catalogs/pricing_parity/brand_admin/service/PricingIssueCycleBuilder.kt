package com.faire.catalogs.pricing_parity.brand_admin.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.DbBrandPricingIssueCycle
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.CatalogPricingViolationAuditQueries
import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.ProductOptionPriceViolationQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseCycleIssueQueries.CycleIssueRow
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.pricing_parity.issue_cycle.service.BrandCycleAppeals
import com.faire.catalogs.pricing_parity.issue_cycle.service.CycleAppealStatus
import com.faire.catalogs.pricing_parity.issue_cycle.service.MispricingCycleResolver
import com.faire.catalogs.pricing_parity.issue_cycle.service.MsrpMispricingIssueSnapshot
import com.faire.catalogs.pricing_parity.issue_cycle.service.isEnforcement
import com.faire.common.Token
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.pricing_parity.admin.CatalogShare
import com.faire.proto.pricing_parity.admin.CycleSource
import com.faire.proto.pricing_parity.admin.PricingIssueCycle
import org.joda.time.DateTime

private const val PERCENT = 100.0

/**
 * Builds the admin tab's [PricingIssueCycle] for one cycle row. Issue counts cover every issue [CycleIssueLoader]
 * puts in the cycle, counted in SQL. `hasOpenAppeal` is true when any appeal [BrandCycleAppeals] links to the cycle
 * is pending, so it agrees with the appeals the tab shows.
 *
 * The catalog share is set only on an open enforcement cycle, computed now with the rule behind `countAsViolation`:
 * WSP counts the products with valid violations on the source audit; MSRP and Amazon count the products of the
 * cycle's egregious, brand-facing issues that are unresolved or resolved. Nothing stores the share when a cycle
 * closes, so a closed cycle has none, and remediation cycles never count as a strike.
 *
 * MSRP ops review attribution (`msrpReviewAuditToken` and `msrpReviewCompletedAt`) is populated only for
 * [PricingProgram.MSRP_ENFORCEMENT] and [PricingProgram.AMAZON_ENFORCEMENT] cycles via a single bounded SQL join
 * from `msrp_review_item_product_options` to the cycle's price issues and `READY_FOR_BRAND` audits (bounded by
 * `windowEnd` on closed cycles so later reviews cannot replace historical cycle attribution).
 */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object PricingIssueCycleBuilder {
    fun build(
        session: ReadSession,
        dbCycle: DbBrandPricingIssueCycle,
        appeals: BrandCycleAppeals,
        now: DateTime,
    ): PricingIssueCycle {
        val (wspAuditToken, issueCounts) = CycleIssueLoader.countIssues(session, dbCycle)
        val isOpen = dbCycle.windowEnd == null
        return PricingIssueCycle(
            token = dbCycle.token.id,
            brandToken = dbCycle.brandToken.id,
            program = dbCycle.program.toAdminProto(),
            isOpen = isOpen,
            windowStart = dbCycle.windowStart.millis,
            windowEnd = dbCycle.windowEnd?.millis,
            closeReason = dbCycle.closeReason?.toAdminProto(),
            actionDeadlineAt = dbCycle.actionDeadlineAt?.millis,
            cooldownStartsAt = dbCycle.cooldownStartsAt?.millis,
            countsAsStrike = dbCycle.countAsViolation.takeUnless { isOpen },
            source = buildSource(session, dbCycle, wspAuditToken),
            issueCounts = issueCounts,
            catalogShare = if (isOpen && dbCycle.program.isEnforcement()) {
                buildCatalogShare(session, dbCycle, wspAuditToken, now)
            } else {
                null
            },
            computedAt = dbCycle.computedAt.millis,
            hasOpenAppeal = appeals.appealsFor(dbCycle.token).any { it.status == CycleAppealStatus.PENDING },
        )
    }

    private fun buildSource(
        session: ReadSession,
        dbCycle: DbBrandPricingIssueCycle,
        wspAuditToken: Token<PRICING_VIOLATION_AUDIT>?,
    ): CycleSource = if (wspAuditToken != null) {
        val wspAudit = CatalogPricingViolationAuditQueries.findByTokenOrNull(session, wspAuditToken)
        CycleSource(
            wspAuditToken = wspAuditToken.id,
            wspAuditState = wspAudit?.reviewState,
            wspVerificationType = wspAudit?.verificationType,
            wspIsSilent = wspAudit?.isSilent,
            wspBrandOutreachSentAt = wspAudit?.brandOutreachSentAt?.millis,
            wspPricingVerifiedAt = wspAudit?.pricingVerifiedAt?.millis,
            firstCapturedAt = dbCycle.firstCaptureAt?.millis,
            lastCapturedAt = dbCycle.lastCaptureAt?.millis,
        )
    } else {
        val msrpReviewAudit = findProducingMsrpReviewAudit(session, dbCycle)
        CycleSource(
            firstIngestedAt = dbCycle.firstIngestion?.millis,
            lastIngestedAt = dbCycle.lastIngestion?.millis,
            firstCapturedAt = dbCycle.firstCaptureAt?.millis,
            lastCapturedAt = dbCycle.lastCaptureAt?.millis,
            msrpReviewAuditToken = msrpReviewAudit?.auditToken?.id,
            msrpReviewCompletedAt = msrpReviewAudit?.readyForBrandAt?.millis,
        )
    }

    private fun findProducingMsrpReviewAudit(
        session: ReadSession,
        dbCycle: DbBrandPricingIssueCycle,
    ): MsrpReviewAuditQueries.ReadyForBrandAudit? {
        if (dbCycle.program != PricingProgram.MSRP_ENFORCEMENT &&
            dbCycle.program != PricingProgram.AMAZON_ENFORCEMENT
        ) {
            return null
        }
        val filter = CycleIssueLoader.msrpRowFilter(session, dbCycle) ?: return null
        return MsrpReviewAuditQueries.findLatestReadyForBrandByCycleIssueFilter(
            session = session,
            filter = filter,
            readyForBrandAtOnOrBefore = dbCycle.windowEnd,
        )
    }

    private fun buildCatalogShare(
        session: ReadSession,
        dbCycle: DbBrandPricingIssueCycle,
        wspAuditToken: Token<PRICING_VIOLATION_AUDIT>?,
        now: DateTime,
    ): CatalogShare {
        val violatingProductCount = if (wspAuditToken != null) {
            ProductOptionPriceViolationQueries.countDistinctValidProductsByPricingViolationAuditToken(session, wspAuditToken)
        } else {
            MispricingCycleResolver.enforcementViolationProductCount(
                CycleIssueLoader.load(session, dbCycle).issues
                    .filterIsInstance<ListedCycleIssue.Msrp>()
                    .map { it.row.toSnapshot() },
            ).toLong()
        }
        val reviewedProductCount = ProductQueries.countPublishedBrandProducts(session, dbCycle.brandToken)
        return CatalogShare(
            violatingProductCount = violatingProductCount,
            reviewedProductCount = reviewedProductCount,
            violatingShare = if (reviewedProductCount > 0) {
                (violatingProductCount.toDouble() / reviewedProductCount).coerceAtMost(1.0)
            } else {
                0.0
            },
            strikeThresholdShare = MispricingCycleResolver.VIOLATION_SHARE_PERCENT / PERCENT,
            asOf = now.millis,
            isFrozen = false,
        )
    }

    private fun CycleIssueRow.toSnapshot(): MsrpMispricingIssueSnapshot = MsrpMispricingIssueSnapshot(
        productToken = productToken,
        source = source,
        issueType = issueType,
        isEgregious = isEgregious == true,
        status = status,
        reviewStatus = reviewStatus,
        capturedAt = capturedAt,
        readyForActionsAt = readyForActionsAt,
        statusChangedAt = statusChangedAt,
    )
}
