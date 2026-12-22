package com.faire.layout.category_page.global_layout_recommenders

import com.faire.proto.data.Retailer.InsiderMembershipState
import faire.promotional_events.PromotionalEventPhase
import org.joda.time.DateTime
import org.joda.time.Days

internal sealed interface MarketAnnouncementBannerVariant {
    data class PreMarket(val showInsiderTagline: Boolean) : MarketAnnouncementBannerVariant

    data object InsiderDay : MarketAnnouncementBannerVariant

    data class ShowtimeDay(val dayNumber: Int) : MarketAnnouncementBannerVariant

    data object FinalDay : MarketAnnouncementBannerVariant
}

internal object MarketAnnouncementBannerVariantResolver {
    fun resolve(
        phase: PromotionalEventPhase?,
        insiderMembershipState: InsiderMembershipState,
        startTime: DateTime,
        endTime: DateTime,
        now: DateTime,
    ): MarketAnnouncementBannerVariant? = when (phase) {
        PromotionalEventPhase.MARKET_LIST,
        PromotionalEventPhase.RETAILER_PRE_SHOW,
        PromotionalEventPhase.PRE_COMPUTE_HOMEPAGE,
        -> MarketAnnouncementBannerVariant.PreMarket(
            showInsiderTagline = showsInsiderPreMarketTagline(insiderMembershipState),
        )
        PromotionalEventPhase.INSIDER_DAY -> resolveInsiderDay(insiderMembershipState)
        PromotionalEventPhase.STANDARD_SHOWTIME -> resolveShowtime(startTime = startTime, endTime = endTime, now = now)
        PromotionalEventPhase.BRAND_PORTAL,
        PromotionalEventPhase.INACTIVE,
        PromotionalEventPhase.PROMOTIONAL_EVENT_PHASE_UNSPECIFIED,
        null,
        -> null
    }

    private fun showsInsiderPreMarketTagline(insiderMembershipState: InsiderMembershipState): Boolean =
        when (insiderMembershipState) {
            InsiderMembershipState.ACTIVE,
            InsiderMembershipState.ELIGIBLE,
            -> true
            InsiderMembershipState.NOT_ELIGIBLE,
            InsiderMembershipState.PAUSED,
            InsiderMembershipState.UNPAID,
            InsiderMembershipState.CHURNED,
            -> false
        }

    private fun resolveInsiderDay(insiderMembershipState: InsiderMembershipState): MarketAnnouncementBannerVariant =
        when (insiderMembershipState) {
            InsiderMembershipState.ACTIVE -> MarketAnnouncementBannerVariant.InsiderDay
            InsiderMembershipState.ELIGIBLE -> MarketAnnouncementBannerVariant.PreMarket(showInsiderTagline = true)
            InsiderMembershipState.NOT_ELIGIBLE,
            InsiderMembershipState.PAUSED,
            InsiderMembershipState.UNPAID,
            InsiderMembershipState.CHURNED,
            -> MarketAnnouncementBannerVariant.PreMarket(showInsiderTagline = false)
        }

    private fun resolveShowtime(startTime: DateTime, endTime: DateTime, now: DateTime): MarketAnnouncementBannerVariant {
        if (Days.daysBetween(now, endTime).days < 1) {
            return MarketAnnouncementBannerVariant.FinalDay
        }
        return MarketAnnouncementBannerVariant.ShowtimeDay(dayNumber = Days.daysBetween(startTime, now).days + 1)
    }
}
