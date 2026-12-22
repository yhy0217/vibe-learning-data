package com.faire.catalogs.pricing_parity.mispricing.service
import com.faire.api.requireRequestNotNull
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType.OVERPRICED
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpDownrankEligibilityFetcher
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineResolver
import com.faire.catalogs.proto.GetMispricingIssuesStatsRequest
import com.faire.catalogs.proto.GetMispricingIssuesStatsResponse
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_POST_DEADLINE_NUDGE_DAYS
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Returns brand-scoped mispricing issue stats used by the monolith to drive the V2
 * mispricing-resolution banner and MSRP enforcement UI. When the request names a market, every count and
 * deadline only covers issues whose reference MSRP is in that market's currency. Downranked counts stay
 * brand-wide because the downrank applies to the whole product in every market.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MispricingIssuesStatsService @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val settings: Settings,
    private val deadlineResolver: MsrpEnforcementDeadlineResolver,
    private val downrankEligibilityFetcher: MsrpDownrankEligibilityFetcher,
    private val marketCurrencyResolver: MispricingMarketCurrencyResolver,
) {
    fun getMispricingIssuesStats(
        request: GetMispricingIssuesStatsRequest,
    ): GetMispricingIssuesStatsResponse {
        val brandToken = requireRequestNotNull(request.brandToken?.toToken<BRAND>()) { "brandToken is required." }
        val now = clock.currentDateTime()
        val capturedAtCutoff = now.minusDays(settings.get(PENDING_PRICE_LOOKBACK_DAYS).toInt())
        val enforcementEnabled = settings.get(brandToken, BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525)
        val issueType = request.issueType?.toDbIssueType()
        val priceRegion = request.geoConstraint?.let { MispricingEditorIssueCountsLoader.priceRegionOf(it) }
        val currency = request.geoConstraint?.let { marketCurrencyResolver.referenceMsrpCurrencyOf(it) }
        val lowMarginThresholdPercent = priceRegion?.let {
            MispricingLowMarginClassifier.thresholdPercent(request.isFoodAndBeverage == true)
        }

        return transactor.callPrimaryReadOnly { session ->
            val egregiousIssuesCount = if (enforcementEnabled) {
                ProductUniverseProductOptionPriceQueries.countEgregiousPendingByBrandToken(
                    session = session,
                    brandToken = brandToken,
                    capturedAtCutoff = null,
                    issueType = issueType,
                    currency = currency,
                )
            } else {
                null
            }
            val egregiousProductCount = if (enforcementEnabled) {
                ProductUniverseProductOptionPriceQueries.countEgregiousPendingProductsByBrandToken(
                    session = session,
                    brandToken = brandToken,
                    issueScope = null,
                    issueType = issueType,
                    currency = currency,
                )
            } else {
                null
            }
            val nonEgregiousIssuesCount = if (enforcementEnabled) {
                ProductUniverseProductOptionPriceQueries.countNonEgregiousPendingByBrandToken(
                    session = session,
                    brandToken = brandToken,
                    capturedAtCutoff = capturedAtCutoff,
                    issueType = issueType,
                    currency = currency,
                )
            } else {
                null
            }
            val pendingIssuesCount = if (enforcementEnabled) {
                requireNotNull(egregiousIssuesCount) + requireNotNull(nonEgregiousIssuesCount)
            } else {
                ProductUniverseProductOptionPriceQueries.countPendingByBrandToken(
                    session = session,
                    brandToken = brandToken,
                    capturedAtCutoff = capturedAtCutoff,
                    issueType = issueType,
                    currency = currency,
                )
            }
            val reviewRequiredIssuesCount = ProductUniverseProductOptionPriceQueries.countReviewRequiredByBrandToken(
                session = session,
                brandToken = brandToken,
                capturedAtCutoff = capturedAtCutoff,
                issueType = issueType,
                currency = currency,
            )
            val issueDeadlines = if (enforcementEnabled) {
                deadlineResolver.issueDeadlinesFor(session, brandToken)
            } else {
                null
            }
            val egregiousPendingRows = if (enforcementEnabled) {
                ProductUniverseProductOptionPriceQueries.findEgregiousPendingStampRows(
                    session = session,
                    brandToken = brandToken,
                    issueScope = null,
                    issueType = issueType,
                    currency = currency,
                )
            } else {
                listOf()
            }
            val egregiousResolutionDueAt = if (issueDeadlines != null) {
                val issueScope = issueDeadlines.issueScope(capturedAtCutoff)
                issueDeadlines.earliestUpcomingDeadline(
                    readyForActionsAts = egregiousPendingRows
                        .filter { issueScope.includes(it.capturedAt, it.readyForActionsAt) }
                        .map { it.readyForActionsAt },
                    now = now,
                )?.millis
            } else {
                null
            }
            val allEgregiousIssuesPastDeadline = if (issueDeadlines != null) {
                egregiousPendingRows.isNotEmpty() &&
                    egregiousPendingRows.none { issueDeadlines.isNotPastDeadline(it.readyForActionsAt, now) }
            } else {
                null
            }
            val egregiousPostDeadlineNudgeActive = if (issueDeadlines != null) {
                val latestPassedDeadline = issueDeadlines.latestPassedDeadline(
                    readyForActionsAts = egregiousPendingRows.map { it.readyForActionsAt },
                    now = now,
                )
                val nudgeWindowStartCutoff = now.minusDays(settings.get(EGREGIOUS_POST_DEADLINE_NUDGE_DAYS).toInt())
                latestPassedDeadline != null && !latestPassedDeadline.isBefore(nudgeWindowStartCutoff)
            } else {
                null
            }
            val egregiousProductCountsByDeadline = issueDeadlines?.productCountsByDeadline(
                rows = egregiousPendingRows,
                now = now,
            )
            val egregiousOptionCountsByDeadline = issueDeadlines?.optionCountsByDeadline(
                rows = egregiousPendingRows,
                now = now,
            )
            val downrankEligibleRows = if (enforcementEnabled) {
                downrankEligibilityFetcher.findDownrankEligibleRowsByBrand(
                    session = session,
                    brandToken = brandToken,
                    now = now,
                )
            } else {
                null
            }
            val appealUnderReviewIssuesCount = if (enforcementEnabled) {
                ProductUniverseProductOptionPriceQueries.countAppealedByBrandToken(
                    session = session,
                    brandToken = brandToken,
                    issueType = issueType,
                    currency = currency,
                )
            } else {
                null
            }
            val editorIssueCounts = if (priceRegion != null && currency != null && lowMarginThresholdPercent != null) {
                MispricingEditorIssueCountsLoader.load(
                    session = session,
                    brandToken = brandToken,
                    priceRegion = priceRegion,
                    currency = currency,
                    issueType = issueType,
                    capturedAtCutoff = capturedAtCutoff,
                    enforcementEnabled = enforcementEnabled,
                    lowMarginThresholdPercent = lowMarginThresholdPercent,
                )
            } else {
                null
            }
            val appealDeniedProductCount = if (egregiousProductCount != 0L && (issueType == null || issueType == OVERPRICED)) {
                MsrpAppealDeniedProductCounter.count(
                    session = session,
                    brandToken = brandToken,
                    currency = currency,
                )
            } else {
                0L
            }
            GetMispricingIssuesStatsResponse(
                pendingIssuesCount = pendingIssuesCount,
                reviewRequiredIssuesCount = reviewRequiredIssuesCount,
                egregiousIssuesCount = egregiousIssuesCount,
                egregiousProductCount = egregiousProductCount,
                nonEgregiousIssuesCount = nonEgregiousIssuesCount,
                egregiousResolutionDueAt = egregiousResolutionDueAt,
                appealUnderReviewIssuesCount = appealUnderReviewIssuesCount,
                allEgregiousIssuesPastDeadline = allEgregiousIssuesPastDeadline,
                egregiousPostDeadlineNudgeActive = egregiousPostDeadlineNudgeActive,
                requiredProductCount = editorIssueCounts?.requiredProductCount,
                atRiskProductCount = editorIssueCounts?.atRiskProductCount,
                inReviewProductCount = editorIssueCounts?.inReviewProductCount,
                declinedProductCount = editorIssueCounts?.declinedProductCount,
                resolvedProductCount = editorIssueCounts?.resolvedProductCount,
                latestResolvedAt = editorIssueCounts?.latestResolvedAt?.millis,
                lowMarginProductCount = editorIssueCounts?.lowMarginProductCount,
                lowMarginThresholdPercent = lowMarginThresholdPercent,
                egregiousPreDeadlineProductCount = egregiousProductCountsByDeadline?.preDeadlineProductCount,
                egregiousPostDeadlineProductCount = egregiousProductCountsByDeadline?.postDeadlineProductCount,
                downrankedProductCount = downrankEligibleRows?.mapToSet { it.productToken }?.size?.toLong(),
                egregiousPreDeadlineOptionCount = egregiousOptionCountsByDeadline?.preDeadlineOptionCount,
                egregiousPostDeadlineOptionCount = egregiousOptionCountsByDeadline?.postDeadlineOptionCount,
                downrankedOptionCount = downrankEligibleRows?.mapToSet { it.productOptionToken }?.size?.toLong(),
                appealDeniedProductCount = appealDeniedProductCount,
            )
        }
    }
}
