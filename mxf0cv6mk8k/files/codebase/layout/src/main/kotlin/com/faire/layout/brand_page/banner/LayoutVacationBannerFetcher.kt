package com.faire.layout.brand_page.banner

import com.faire.brand_view.BrandViewBannerResponse
import com.faire.brand_view.BrandViewBannerResponse.BannerCtaAction
import com.faire.brand_view.BrandViewBannerResponse.BannerCtaAction.OpenModalAction
import com.faire.brand_view.BrandViewBannerResponse.BannerCtaAction.OpenModalAction.ContentSection
import com.faire.brand_view.BrandViewBannerResponse.BannerCtaAction.OpenModalAction.ContentSection.Segment
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.nullIfBlank
import com.faire.common.toDateTime
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.LayoutProductDetailPageSettings.ENABLE_LAYOUT_VACATION_BANNER_261214
import com.faire.layout.brand_page.BrandStyleColorResolver
import com.faire.localization.DateFormatter
import com.faire.localization.FaireDateFormat
import com.faire.localization.StringTranslator
import com.faire.proto.data.TextStyleType
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.shared.RichText
import com.faire.proto.layout.shared.RichTextSegment
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val SUBTITLE_KEY = "layout.brand_page.vacation_banner.subtitle"
private const val DESCRIPTION_KEY = "layout.brand_page.vacation_banner.description"
private const val MODAL_TITLE_KEY = "layout.brand_page.vacation_banner.modal.pause_mode_title"
private const val SEE_DETAILS_KEY = "brand_view.promo.cta.see_details"

private const val ANALYTICS_IDENTIFIER = "brandOnPause"

private const val FALLBACK_BANNER_COLOR = "#7D3E1E"
private const val BANNER_TEXT_COLOR = "#FFFFFF"

/**
 * Builds the brand page banner telling a retailer that the brand is on pause (its vacation window), ported from the
 * monolith's brand view banner graph so the layout banner endpoint can serve it.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutVacationBannerFetcher @Inject constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val brandStyleColorResolver: BrandStyleColorResolver,
    private val clock: Clock,
    private val dateFormatter: DateFormatter,
    private val stringTranslator: StringTranslator,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun getBannerOrNull(brandToken: Token<BRAND>): BrandViewBannerResponse? {
        val brand = layoutEntitiesProvider.getLayoutBrandsByToken(setOf(brandToken))[brandToken] ?: return null
        if (!canViewBrand(brandToken, brand)) return null
        val brandName = brand.name ?: return null
        val vacationEndDate = brand.activeVacationEndDateOrNull(clock.currentTimeMillis()) ?: return null

        val subtitle = stringTranslator.get(
            SUBTITLE_KEY,
            mapOf(
                "brandName" to brandName,
                "endDate" to dateFormatter.format(vacationEndDate.toDateTime(), FaireDateFormat.SHORT_DATE),
            ),
        )
        val bannerMessage = brand.vacationBannerText?.nullIfBlank() ?: subtitle
        val brandColor = brandStyleColorResolver.getBrandColorOrNull(brandToken)

        return BrandViewBannerResponse(
            bannerMessage = bannerMessage,
            bannerCtaText = stringTranslator.get(SEE_DETAILS_KEY),
            bannerColor = brandColor ?: FALLBACK_BANNER_COLOR,
            bannerTextColor = BANNER_TEXT_COLOR,
            analyticsIdentifier = ANALYTICS_IDENTIFIER,
            bannerCtaAction = BannerCtaAction(
                openModalAction = OpenModalAction(
                    title = stringTranslator.get(MODAL_TITLE_KEY),
                    contentSections = listOf(subtitle, stringTranslator.get(DESCRIPTION_KEY)).map { content ->
                        ContentSection(
                            segments = listOf(Segment(text = paragraph(content))),
                            analyticsIdentifier = ANALYTICS_IDENTIFIER,
                        )
                    },
                ),
            ),
            settingToAssign = ENABLE_LAYOUT_VACATION_BANNER_261214.name,
        )
    }

    private fun canViewBrand(brandToken: Token<BRAND>, brand: LayoutBrand): Boolean {
        val sessionData = sessionDataProvider.get()
        if (brand.active != true && sessionData?.let { it.isEmployee || it.isUserOf(brandToken) } != true) return false
        return brand.isInternal != true || sessionData?.isAdmin == true
    }

    private fun paragraph(content: String): RichText {
        return RichText(segments = listOf(RichTextSegment(content = content, type = TextStyleType.PARAGRAPH)))
    }
}

private fun LayoutBrand.activeVacationEndDateOrNull(now: Long): Long? {
    val vacationStartDate = vacationStartDate ?: return null
    val vacationEndDate = vacationEndDate ?: return null

    return vacationEndDate.takeIf { now > vacationStartDate && now < vacationEndDate }
}
