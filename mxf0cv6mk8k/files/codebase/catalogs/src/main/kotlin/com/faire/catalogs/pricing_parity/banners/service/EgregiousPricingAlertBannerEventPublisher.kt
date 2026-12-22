package com.faire.catalogs.pricing_parity.banners.service
import com.faire.alert_banner.BrandAlertBannerEvent
import com.faire.alert_banner.BrandAlertBannerEvent.Operation
import com.faire.alert_banner.BrandAlertBannerEvent.Operation.HIDE
import com.faire.alert_banner.BrandAlertBannerEvent.Operation.SHOW
import com.faire.alert_banner.EgregiousPricingAlertBannerData
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementDeadlineResolver
import com.faire.catalogs.pricing_parity.enforcement.service.MsrpEnforcementIssueDeadlines
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.EventPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_GLOBAL_ALERT_260629
import com.faire.proto.data.AlertBannerType.MSRP_EGREGIOUS_PRICING_ENFORCEMENT
import com.faire.settings.Settings
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class EgregiousPricingAlertBannerEventPublisher @Inject constructor(
    private val clock: Clock,
    private val deadlineResolver: MsrpEnforcementDeadlineResolver,
    private val eventPublisher: EventPublisher,
    private val gson: Gson,
    private val settings: Settings,
    private val transactor: Transactor,
) {
    fun maybePublishShow(brandToken: Token<BRAND>) {
        if (!isGlobalAlertEnabled(brandToken)) return

        val now = clock.currentDateTime()
        val bannerData = transactor.callPrimaryReadOnly { session ->
            val issueDeadlines = deadlineResolver.issueDeadlinesFor(session, brandToken)
            val readyForActionsAts = findInScopeEgregiousPendingReadyForActionsAts(session, brandToken, issueDeadlines, now)
            if (readyForActionsAts.none { issueDeadlines.isNotPastDeadline(it, now) }) {
                null
            } else {
                EgregiousPricingAlertBannerData(
                    resolutionDueAtMillis = issueDeadlines.earliestUpcomingDeadline(readyForActionsAts, now)?.millis,
                    hasUnresolvedPendingPricingIssues = true,
                )
            }
        } ?: return

        publish(brandToken = brandToken, operation = SHOW, data = bannerData)
    }

    fun maybePublishHideIfNoActiveEgregiousAlert(brandToken: Token<BRAND>) {
        if (!isGlobalAlertEnabled(brandToken)) return

        val now = clock.currentDateTime()
        val hasActiveEgregiousIssue = transactor.callPrimaryReadOnly { session ->
            val issueDeadlines = deadlineResolver.issueDeadlinesFor(session, brandToken)
            findInScopeEgregiousPendingReadyForActionsAts(session, brandToken, issueDeadlines, now)
                .any { issueDeadlines.isNotPastDeadline(it, now) }
        }
        if (hasActiveEgregiousIssue) return

        publish(brandToken, HIDE, data = null)
    }

    private fun findInScopeEgregiousPendingReadyForActionsAts(
        session: ReadSession,
        brandToken: Token<BRAND>,
        issueDeadlines: MsrpEnforcementIssueDeadlines,
        now: DateTime,
    ): List<DateTime?> = ProductUniverseProductOptionPriceQueries.findEgregiousPendingStampRows(
        session = session,
        brandToken = brandToken,
        issueScope = issueDeadlines.issueScope(
            capturedAtCutoff = now.minusDays(settings.get(PENDING_PRICE_LOOKBACK_DAYS).toInt()),
        ),
    ).map { it.readyForActionsAt }

    private fun isGlobalAlertEnabled(brandToken: Token<BRAND>): Boolean =
        settings.get(brandToken, BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525) &&
            settings.get(brandToken, BRAND_EGREGIOUS_PRICING_GLOBAL_ALERT_260629)

    private fun publish(brandToken: Token<BRAND>, operation: Operation, data: EgregiousPricingAlertBannerData?) {
        eventPublisher.publish(
            BrandAlertBannerEvent(
                type = MSRP_EGREGIOUS_PRICING_ENFORCEMENT,
                brandToken = brandToken,
                operation = operation,
                data = data?.let { gson.toJson(it) },
            ),
        )
    }
}
