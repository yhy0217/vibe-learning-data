package com.faire.catalogs.pricing_parity.issue_cycle.service

import com.faire.catalogs.persistence.pricing_parity.issue_cycle.entities.PricingProgram.WSP_ENFORCEMENT
import com.faire.catalogs.persistence.pricing_parity.issue_cycle.queries.BrandPricingIssueCycleQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities.CatalogMsrpAppealDecision
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.CatalogPricingViolationAuditAppealQueries
import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.CatalogPricingViolationAuditQueries
import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.ProductOptionPriceViolationQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.pricing_parity.AppealDecision
import com.faire.proto.pricing_parity.PricingReviewState
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)
// Safety cap when loading recent cycle rows to resolve the open cycle and last close.
private const val HISTORY_MAX_RESULTS = 100
// Page size for WSP audit listing and MSRP issue pagination.
private const val UPSTREAM_MAX_RESULTS = 500

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class BrandPricingIssueCycleRefreshInputLoader @Inject constructor(
    private val settings: Settings,
) {
    fun loadRefreshInput(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): BrandPricingIssueCycleRefreshInput {
        val cycles = BrandPricingIssueCycleQueries.findRefreshHistoryByBrandToken(
            session = session,
            brandToken = brandToken,
            maxResults = HISTORY_MAX_RESULTS,
        )
        val openCycle = cycles.singleOrNull { it.windowEnd == null }
        val lastClosed = cycles.asSequence()
            .filter { it.windowEnd != null }
            .maxByOrNull { cycle -> cycle.windowEnd!! }
        val lastClosedWsp = cycles.asSequence()
            .filter { it.windowEnd != null && it.program == WSP_ENFORCEMENT }
            .maxByOrNull { cycle -> cycle.windowEnd!! }
        val isWspOpen = openCycle?.program == WSP_ENFORCEMENT
        val capturedAtOnOrAfter = (openCycle ?: lastClosed)?.metadata?.capturedAtOnOrAfter(
            openFirstCaptureAt = openCycle?.firstCaptureAt,
            lastClosedWindowEnd = lastClosed?.windowEnd,
        )

        return BrandPricingIssueCycleRefreshInput(
            history = CycleHistorySnapshot(
                openCycle = openCycle?.let { cycle ->
                    OpenCycleSnapshot(
                        program = cycle.program,
                        windowStart = cycle.windowStart,
                        countAsViolation = cycle.countAsViolation,
                        sourceAuditToken = cycle.sourceAuditToken,
                        actionDeadlineAt = cycle.actionDeadlineAt,
                    )
                },
                lastClosedWindowEnd = lastClosed?.windowEnd,
                lastClosedWspSourceAuditToken = lastClosedWsp?.sourceAuditToken,
            ),
            wsp = if (isWspOpen || openCycle == null) {
                loadWholesalePriceAudit(
                    session = session,
                    brandToken = brandToken,
                    sourceAuditToken = openCycle?.takeIf { it.program == WSP_ENFORCEMENT }?.sourceAuditToken,
                )
            } else {
                null
            },
            msrpMispricing = if (isWspOpen) {
                null
            } else {
                loadMsrpMispricing(session, brandToken, capturedAtOnOrAfter)
            },
            catalogProductCount = countCatalogProducts(session, brandToken),
            policy = CyclePolicy(
                resolutionDeadlineDays = settings.get(EGREGIOUS_RESOLUTION_DEADLINE_DAYS).toInt(),
                isStoredDeadlineReadEnabled = settings.get(MSRP_ENFORCEMENT_STORED_DEADLINES_ENABLED_261013),
            ),
        )
    }

    fun loadBatchCycleCloseInput(
        session: ReadSession,
        brandToken: Token<BRAND>,
        cycle: OpenBatchCycleSnapshot,
        lastCaptureAt: DateTime?,
        sourceAuditToken: String?,
    ): BatchCycleCloseInput {
        val isWsp = cycle.program == WSP_ENFORCEMENT
        return BatchCycleCloseInput(
            cycle = cycle,
            issues = if (isWsp) {
                listOf()
            } else {
                loadMsrpMispricingIssues(
                    session = session,
                    brandToken = brandToken,
                    capturedAtOnOrAfter = cycle.firstCaptureAt,
                    capturedAtOnOrBefore = lastCaptureAt,
                )
            },
            msrpAppeal = if (isWsp) null else loadMsrpAppeal(session, brandToken),
            catalogProductCount = countCatalogProducts(session, brandToken),
            wsp = if (isWsp) loadWholesalePriceAudit(session, brandToken, sourceAuditToken) else null,
        )
    }

    private fun countCatalogProducts(session: ReadSession, brandToken: Token<BRAND>): Int =
        ProductQueries.countPublishedBrandProducts(session, brandToken).toInt()

    private fun loadMsrpMispricing(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtOnOrAfter: DateTime?,
    ): MsrpMispricingSnapshot? {
        val issues = loadMsrpMispricingIssues(
            session = session,
            brandToken = brandToken,
            capturedAtOnOrAfter = capturedAtOnOrAfter,
            capturedAtOnOrBefore = null,
        )
        if (issues.isEmpty()) return null

        return MsrpMispricingSnapshot(
            issues = issues,
            msrpAppeal = loadMsrpAppeal(session, brandToken),
            msrpSourceAuditToken = loadMsrpSourceAuditToken(session, brandToken),
        )
    }

    private fun loadMsrpMispricingIssues(
        session: ReadSession,
        brandToken: Token<BRAND>,
        capturedAtOnOrAfter: DateTime?,
        capturedAtOnOrBefore: DateTime?,
    ): List<MsrpMispricingIssueSnapshot> {
        return ProductUniverseProductOptionPriceQueries.findIssueRowsByBrandTokenAndCapturedAtRange(
            session = session,
            brandToken = brandToken,
            capturedAtOnOrAfter = capturedAtOnOrAfter,
            capturedAtOnOrBefore = capturedAtOnOrBefore,
            pageSize = UPSTREAM_MAX_RESULTS,
        ).map { row ->
            MsrpMispricingIssueSnapshot(
                productToken = row.productToken,
                source = row.source,
                issueType = row.issueType,
                isEgregious = row.isEgregious == true,
                status = row.status,
                reviewStatus = row.reviewStatus,
                capturedAt = row.capturedAt,
                readyForActionsAt = row.readyForActionsAt,
                statusChangedAt = row.statusChangedAt,
            )
        }
    }

    private fun loadWholesalePriceAudit(
        session: ReadSession,
        brandToken: Token<BRAND>,
        sourceAuditToken: String?,
    ): WholesalePriceAuditSnapshot? {
        val dbAudits = CatalogPricingViolationAuditQueries.findByBrandToken(
            session = session,
            brandToken = brandToken,
            maxResults = UPSTREAM_MAX_RESULTS,
        )
        val openAuditToken = sourceAuditToken?.toToken<PRICING_VIOLATION_AUDIT>()
        val dbAudit = if (openAuditToken != null) {
            val foundAudit = dbAudits.find { it.token == openAuditToken }
                ?: CatalogPricingViolationAuditQueries.findByTokenOrNull(session, openAuditToken)
            if (foundAudit == null) {
                logger.error(
                    "Open WSP cycle source audit was not found",
                    CustomLogDetails.metadata(
                        "brandToken" to brandToken,
                        "sourceAuditToken" to openAuditToken,
                    ),
                )
                return null
            }
            foundAudit
        } else {
            dbAudits.firstOrNull { dbRow ->
                !dbRow.isSilent && dbRow.reviewState == PricingReviewState.BRAND_OUTREACH
            } ?: dbAudits.firstOrNull { !it.isSilent }
        } ?: return null

        val dbAppeal = CatalogPricingViolationAuditAppealQueries.findByPricingViolationAuditToken(
            session = session,
            pricingViolationAuditToken = dbAudit.token,
            maxResults = HISTORY_MAX_RESULTS,
        ).maxByOrNull { it.createdAt }

        return WholesalePriceAuditSnapshot(
            auditToken = dbAudit.token.id,
            isBrandFacing = !dbAudit.isSilent && dbAudit.reviewState == PricingReviewState.BRAND_OUTREACH,
            deadlineAt = dbAudit.deadlineAt,
            brandOutreachSentAt = dbAudit.brandOutreachSentAt,
            createdAt = dbAudit.createdAt,
            firstIngestion = dbAudit.brandOutreachSentAt ?: dbAudit.createdAt,
            lastIngestion = dbAudit.updatedAt,
            violationProductCount = ProductOptionPriceViolationQueries
                .countDistinctValidProductsByPricingViolationAuditToken(session, dbAudit.token)
                .toInt(),
            remediatedCount = ProductOptionPriceViolationQueries
                .countResolvedValidByPricingViolationAuditToken(session, dbAudit.token)
                .toInt(),
            unresolvedCount = ProductOptionPriceViolationQueries
                .countDistinctUnresolvedValidProductsByPricingViolationAuditToken(session, dbAudit.token)
                .toInt(),
            lastRemediatedAt = ProductOptionPriceViolationQueries
                .findLatestValidResolvedAtByPricingViolationAuditToken(session, dbAudit.token),
            appeal = dbAppeal?.let { appeal ->
                AppealDecisionSnapshot(
                    isOpen = appeal.appealDecision == null ||
                        appeal.appealDecision == AppealDecision.APPEAL_DECISION_UNKNOWN,
                    approved = when (appeal.appealDecision) {
                        AppealDecision.APPROVED -> true
                        AppealDecision.REJECTED -> false
                        AppealDecision.APPEAL_DECISION_UNKNOWN, null -> null
                    },
                    decidedAt = appeal.respondedAt,
                    submittedAt = appeal.createdAt,
                )
            },
        )
    }

    private fun loadMsrpAppeal(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): AppealDecisionSnapshot? {
        val dbAppeals = MsrpViolationAppealQueries.findByBrandToken(
            session = session,
            brandToken = brandToken,
            maxResults = HISTORY_MAX_RESULTS,
        )
        if (dbAppeals.isEmpty()) return null

        val dbOpen = dbAppeals.find { it.decision == null }
        val dbLatest = dbAppeals.first()
        return AppealDecisionSnapshot(
            isOpen = dbOpen != null,
            approved = when (dbLatest.decision) {
                CatalogMsrpAppealDecision.APPROVED -> true
                CatalogMsrpAppealDecision.REJECTED -> false
                null -> null
            },
            decidedAt = dbLatest.decidedAt,
            submittedAt = dbOpen?.createdAt ?: dbLatest.createdAt,
        )
    }

    private fun loadMsrpSourceAuditToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): String? = MsrpReviewAuditQueries.findByBrandTokensAndStates(
        session = session,
        brandTokens = setOf(brandToken),
        states = setOf(MsrpReviewAuditState.READY_FOR_BRAND),
    ).maxByOrNull { dbAudit -> dbAudit.readyForBrandAt ?: dbAudit.createdAt }?.token?.id
}
