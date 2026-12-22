package com.faire.catalogs.pricing_parity.enforcement.service
import com.faire.catalogs.persistence.pricing_parity.msrp_appeal.queries.MsrpViolationAppealQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.MsrpEnforcementIssueScope
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailSendTrackingService
import com.faire.catalogs.pricing_parity.email.service.MsrpEmailType
import com.faire.catalogs.pricing_parity.email.service.findBrandTokensSentSince
import com.faire.catalogs.settings.PricingResolutionSettings.MSRP_ENFORCEMENT_EMAIL_CAP_MONTHS
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_GLOBAL_ALERT_260629
import com.faire.settings.Settings
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.joda.time.Interval
import org.joda.time.Months

internal object MsrpEnforcementEligibilityResolver {

    fun enforcementEnabledBrandsWithPendingIssues(
        session: ReadSession,
        settings: Settings,
        clock: Clock,
    ): Set<Token<BRAND>> = filterEnforcementEnabledBrands(
        settings = settings,
        brandTokens = brandTokensWithPendingIssuesInLookback(session, settings, clock),
    )

    fun enforcementEnabledBrandsWithPendingIssuesInRound(
        session: ReadSession,
        settings: Settings,
        clock: Clock,
        deadlineResolver: MsrpEnforcementDeadlineResolver,
    ): Set<Token<BRAND>> {
        val openCycleWindowStartsByBrandToken = deadlineResolver.openCycleWindowStartsByBrandToken(session)
        val readyForActionsAtsByBrandToken =
            ProductUniverseProductOptionPriceQueries.findDistinctPendingReadyForActionsAtByBrandTokens(
                session = session,
                brandTokens = openCycleWindowStartsByBrandToken.keys,
                capturedAtCutoff = null,
            )
        val brandTokensWithPendingIssuesInOpenCycle = openCycleWindowStartsByBrandToken
            .filter { (brandToken, windowStart) ->
                readyForActionsAtsByBrandToken[brandToken].orEmpty().any { !it.isBefore(windowStart) }
            }
            .keys
        return filterEnforcementEnabledBrands(
            settings = settings,
            brandTokens = brandTokensWithPendingIssuesInLookback(session, settings, clock) +
                brandTokensWithPendingIssuesInOpenCycle,
        )
    }

    private fun brandTokensWithPendingIssuesInLookback(
        session: ReadSession,
        settings: Settings,
        clock: Clock,
    ): Set<Token<BRAND>> = ProductUniverseProductOptionPriceQueries.findBrandTokensWithPendingPricesSince(
        session = session,
        capturedAtCutoff = lookbackCutoff(settings, clock.currentDateTime()),
        isEgregious = true,
    )

    /** Restricts [brandTokens] to those with the egregious-pricing enforcement brand feature toggle enabled. */
    fun filterEnforcementEnabledBrands(
        settings: Settings,
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) {
            return setOf()
        }
        val enforcementEnabledByBrand = settings.batchRead(
            brandTokens,
            BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525,
        )
        return brandTokens.filter { enforcementEnabledByBrand[it] == true }.toSet()
    }

    data class GlobalAlertEgregiousBannerBrandSets(
        val showBrands: Set<Token<BRAND>>,
        val hideBrands: Set<Token<BRAND>>,
    )

    fun globalAlertEnabledBrandsForEgregiousBannerReconciliation(
        session: ReadSession,
        settings: Settings,
        clock: Clock,
        deadlineResolver: MsrpEnforcementDeadlineResolver,
    ): GlobalAlertEgregiousBannerBrandSets {
        val now = clock.currentDateTime()
        val capturedAtCutoff = lookbackCutoff(settings, now)
        val openCycleWindowStartsByBrandToken = deadlineResolver.openCycleWindowStartsByBrandToken(session)
        val egregiousPendingRowsInLookback = ProductUniverseProductOptionPriceQueries.findEgregiousPendingStampRows(
            session = session,
            brandToken = null,
            issueScope = MsrpEnforcementIssueScope(capturedAtCutoff = capturedAtCutoff, openCycleWindowStart = null),
        ).filter { it.brandToken !in openCycleWindowStartsByBrandToken }
        val egregiousPendingRowsOfOpenCycleBrands =
            ProductUniverseProductOptionPriceQueries.findEgregiousPendingStampRowsInOpenCycleScope(
                session = session,
                capturedAtCutoff = capturedAtCutoff,
                openCycleWindowStartsByBrandToken = openCycleWindowStartsByBrandToken,
            )
        val egregiousPendingRowsInScope = egregiousPendingRowsInLookback + egregiousPendingRowsOfOpenCycleBrands
        val brandsWithPendingEgregiousIssuesInScope = egregiousPendingRowsInScope.mapToSet { it.brandToken }
        val issueDeadlinesByBrandToken = deadlineResolver.issueDeadlinesByBrandToken(
            session = session,
            brandTokens = brandsWithPendingEgregiousIssuesInScope,
        )
        val brandsWithActiveEgregiousIssues = egregiousPendingRowsInScope
            .filter { row ->
                issueDeadlinesByBrandToken.getValue(row.brandToken).isNotPastDeadline(row.readyForActionsAt, now)
            }
            .mapToSet { it.brandToken }
        return GlobalAlertEgregiousBannerBrandSets(
            showBrands = filterGlobalAlertEnabledBrands(settings, brandsWithActiveEgregiousIssues),
            hideBrands = filterGlobalAlertEnabledBrands(
                settings = settings,
                candidateBrandTokens = brandsWithPendingEgregiousIssuesInScope - brandsWithActiveEgregiousIssues,
            ),
        )
    }

    private fun filterGlobalAlertEnabledBrands(
        settings: Settings,
        candidateBrandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        if (candidateBrandTokens.isEmpty()) {
            return setOf()
        }
        val enforcementEnabledByBrand = settings.batchRead(
            candidateBrandTokens,
            BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525,
        )
        val globalAlertEnabledByBrand = settings.batchRead(
            candidateBrandTokens,
            BRAND_EGREGIOUS_PRICING_GLOBAL_ALERT_260629,
        )
        return candidateBrandTokens.filter {
            enforcementEnabledByBrand[it] == true && globalAlertEnabledByBrand[it] == true
        }.toSet()
    }

    fun deadlinesDueOnDay(
        clock: Clock,
        deadlinesByBrandToken: Map<Token<BRAND>, MsrpEnforcementDeadline>,
        daysBeforeDeadline: Int,
    ): Map<Token<BRAND>, MsrpEnforcementDeadline> {
        val deadlineDayStart = clock.currentDateTime().withTimeAtStartOfDay().plusDays(daysBeforeDeadline)
        val deadlineDay = Interval(deadlineDayStart, deadlineDayStart.plusDays(1))
        return deadlinesByBrandToken.filterValues { deadlineDay.contains(it.deadlineAt) }
    }

    fun deadlinesDueByToday(
        clock: Clock,
        deadlinesByBrandToken: Map<Token<BRAND>, MsrpEnforcementDeadline>,
    ): Map<Token<BRAND>, MsrpEnforcementDeadline> {
        val startOfTomorrow = clock.currentDateTime().withTimeAtStartOfDay().plusDays(1)
        return deadlinesByBrandToken.filterValues { it.deadlineAt.isBefore(startOfTomorrow) }
    }

    fun keepBrandsInCurrentOutreachRound(
        settings: Settings,
        clock: Clock,
        msrpEmailSendTrackingService: MsrpEmailSendTrackingService,
        deadlinesByBrandToken: Map<Token<BRAND>, MsrpEnforcementDeadline>,
    ): Map<Token<BRAND>, MsrpEnforcementDeadline> {
        if (deadlinesByBrandToken.isEmpty()) {
            return mapOf()
        }
        val capStart = emailCapStart(settings, clock)
        val outreachSentAtByBrandToken = msrpEmailSendTrackingService.getLastSentAtByBrand(
            brandTokens = deadlinesByBrandToken.keys,
            emailType = MsrpEmailType.ENFORCEMENT_OUTREACH,
        )
        return deadlinesByBrandToken.filter { (brandToken, deadline) ->
            val outreachSentAt = outreachSentAtByBrandToken[brandToken] ?: return@filter false
            outreachSentAt.isAfter(roundStart(deadline.openCycleWindowStart, capStart)) &&
                !deadline.deadlineAt.isBefore(outreachSentAt)
        }
    }

    fun excludeBrandsSentInRound(
        settings: Settings,
        clock: Clock,
        msrpEmailSendTrackingService: MsrpEmailSendTrackingService,
        deadlinesByBrandToken: Map<Token<BRAND>, MsrpEnforcementDeadline>,
        emailType: MsrpEmailType,
    ): Set<Token<BRAND>> {
        if (deadlinesByBrandToken.isEmpty()) {
            return setOf()
        }
        val capStart = emailCapStart(settings, clock)
        val lastSentAtByBrandToken = msrpEmailSendTrackingService.getLastSentAtByBrand(
            brandTokens = deadlinesByBrandToken.keys,
            emailType = emailType,
        )
        return deadlinesByBrandToken.filterNot { (brandToken, deadline) ->
            val lastSentAt = lastSentAtByBrandToken[brandToken] ?: return@filterNot false
            lastSentAt.isAfter(roundStart(deadline.openCycleWindowStart, capStart))
        }.keys
    }

    fun roundStart(settings: Settings, clock: Clock, openCycleWindowStart: DateTime?): DateTime =
        roundStart(openCycleWindowStart, emailCapStart(settings, clock))

    private fun roundStart(openCycleWindowStart: DateTime?, capStart: DateTime): DateTime =
        openCycleWindowStart?.withZone(DateTimeZone.UTC)?.withTimeAtStartOfDay() ?: capStart

    /** Removes brands sent [emailType] within [MSRP_ENFORCEMENT_EMAIL_CAP_MONTHS] (repeat-send cap). */
    fun excludeBrandsSentWithinCap(
        settings: Settings,
        clock: Clock,
        msrpEmailSendTrackingService: MsrpEmailSendTrackingService,
        brandTokens: Set<Token<BRAND>>,
        emailType: MsrpEmailType,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) {
            return setOf()
        }
        val recentlySent = msrpEmailSendTrackingService.findBrandTokensSentSince(
            brandTokens = brandTokens,
            emailType = emailType,
            sinceExclusive = emailCapStart(settings, clock),
            endExclusive = clock.currentDateTime().plusSeconds(1),
        )
        return brandTokens - recentlySent
    }

    private fun emailCapStart(settings: Settings, clock: Clock): DateTime =
        clock.currentDateTime().minus(Months.months(settings.get(MSRP_ENFORCEMENT_EMAIL_CAP_MONTHS).toInt()))

    private fun lookbackCutoff(settings: Settings, now: DateTime): DateTime =
        now.minusDays(settings.get(PENDING_PRICE_LOOKBACK_DAYS).toInt())

    /**
     * Removes brands with an appeal currently under review (an open, undecided appeal). The standard enforcement
     * reminder cadence pauses for these brands; downranking itself continues and appeal-specific comms cover them.
     */
    fun excludeBrandsWithOpenAppeal(
        session: ReadSession,
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) {
            return setOf()
        }
        val brandTokensWithOpenAppeal = MsrpViolationAppealQueries.findBrandTokensWithOpenAppeal(
            session = session,
            brandTokens = brandTokens,
        )
        return brandTokens - brandTokensWithOpenAppeal
    }

    /**
     * Removes brands sent [emailType] within the last [days] (recurring-send freshness window). Unlike
     * [excludeBrandsSentWithinCap] this is a day-granularity window used by the repeating reminder, whose
     * send is re-stamped every time.
     */
    fun excludeBrandsSentWithinDays(
        clock: Clock,
        msrpEmailSendTrackingService: MsrpEmailSendTrackingService,
        brandTokens: Set<Token<BRAND>>,
        emailType: MsrpEmailType,
        days: Int,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) {
            return setOf()
        }
        val sinceExclusive = clock.currentDateTime().minusDays(days)
        val recentlySent = msrpEmailSendTrackingService.findBrandTokensSentSince(
            brandTokens = brandTokens,
            emailType = emailType,
            sinceExclusive = sinceExclusive,
            endExclusive = clock.currentDateTime().plusSeconds(1),
        )
        return brandTokens - recentlySent
    }

    /**
     * Removes brands that received an appeal-decision outcome email within the last [days]. Coordinates the
     * recurring post-deadline reminder with the appeal-decision emails (D-series): an appeal-decision email
     * already tells the brand about the same products, so it resets the reminder freshness clock and
     * suppresses the next generic still-downranked reminder rather than double-messaging.
     */
    fun excludeBrandsWithRecentAppealDecisionEmail(
        session: ReadSession,
        clock: Clock,
        brandTokens: Set<Token<BRAND>>,
        days: Int,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) {
            return setOf()
        }
        val recentlyEmailedBrandTokens = MsrpViolationAppealQueries.findBrandTokensWithDecisionEmailSentSince(
            session = session,
            brandTokens = brandTokens,
            since = clock.currentDateTime().minusDays(days),
        )
        return brandTokens - recentlyEmailedBrandTokens
    }
}
