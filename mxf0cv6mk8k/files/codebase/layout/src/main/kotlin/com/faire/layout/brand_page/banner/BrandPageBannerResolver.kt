package com.faire.layout.brand_page.banner

import com.faire.brand_view.BrandViewBannerResponse
import com.faire.brand_view.BrandViewBannerResponse.Surface
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.SessionDataProvider
import com.faire.layout.LayoutProductDetailPageSettings.ENABLE_LAYOUT_VACATION_BANNER_261214
import com.faire.layout.brand_page.metrics.BrandPageBannerRequestMetric
import com.faire.layout.brand_page.metrics.BrandPageBannerRequestMetric.Labels
import com.faire.layout.proximity_insight.BrandPageProximityInsightBannerFetcher
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Picks the one banner shown above a brand's listings: the vacation banner when the brand is on pause and the viewer
 * is in the rollout, otherwise the banner the requesting surface shows by default.
 */
@Singleton
internal class BrandPageBannerResolver @Inject constructor(
    private val layoutVacationBannerFetcher: LayoutVacationBannerFetcher,
    private val brandPageProximityInsightBannerFetcher: BrandPageProximityInsightBannerFetcher,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
) {
    fun getBanner(brandToken: Token<BRAND>, surface: Surface): BrandViewBannerResponse {
        val banner = vacationBannerOrNull(brandToken) ?: surfaceBanner(brandToken, surface)
        BrandPageBannerRequestMetric.increment(
            Labels.SURFACE withValue surface,
            Labels.HAS_BANNER withValue (banner.bannerMessage != null),
        )
        return banner
    }

    private fun vacationBannerOrNull(brandToken: Token<BRAND>): BrandViewBannerResponse? {
        val sessionData = sessionDataProvider.get() ?: return null
        if (!settings.get(sessionData, ENABLE_LAYOUT_VACATION_BANNER_261214)) return null
        return layoutVacationBannerFetcher.getBannerOrNull(brandToken)
    }

    private fun surfaceBanner(brandToken: Token<BRAND>, surface: Surface): BrandViewBannerResponse {
        return when (surface) {
            Surface.SURFACE_UNKNOWN, Surface.BRAND_PAGE -> brandPageProximityInsightBannerFetcher.getBanner(brandToken)
            Surface.PDP -> BrandViewBannerResponse()
        }
    }
}
