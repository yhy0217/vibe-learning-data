package com.faire.layout.proximity_insight

import com.faire.brand_view.BrandViewBannerResponse
import com.faire.brand_view.BrandViewBannerResponse.BannerCtaAction
import com.faire.brand_view.BrandViewBannerResponse.BannerCtaAction.OpenModalAction
import com.faire.brand_view.BrandViewBannerResponse.BannerCtaAction.OpenModalAction.ContentSection
import com.faire.brand_view.BrandViewBannerResponse.BannerCtaAction.OpenModalAction.ContentSection.Cta
import com.faire.brand_view.BrandViewBannerResponse.BannerCtaAction.OpenModalAction.ContentSection.Segment
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.core.session.SessionDataProvider
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.brand_page.BrandStyleColorResolver
import com.faire.localization.StringTranslator
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.TextStyleType
import com.faire.proto.layout.shared.RichText
import com.faire.proto.layout.shared.RichTextSegment
import com.faire.proximity_insight.BrandPageProximityInsightSetting.SHOW_BRAND_PAGE_PROXIMITY_INSIGHT_BANNER_260914
import com.faire.proximity_insight.ProximityInsightBannerVisibilityResolver
import com.faire.proximity_insight.ProximityInsightClaimedRadius
import com.faire.proximity_insight.ProximityInsightDecision
import com.faire.proximity_insight.ProximityInsightDecisionRecorder
import com.faire.proximity_insight.ProximityInsightDecisionResolver
import com.faire.proximity_insight.ProximityInsightDistanceUnit.KILOMETERS
import com.faire.proximity_insight.ProximityInsightDistanceUnit.MILES
import com.faire.proximity_insight.ProximityInsightViewerProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val NO_BANNER = BrandViewBannerResponse()

private const val BANNER_MESSAGE_KEY = "layout.brand_page.proximity_insight.banner.message"
private const val LEARN_MORE_KEY = "brand_view.promo.cta.learn_more"
private const val MODAL_TITLE_KEY = "layout.brand_page.proximity_insight.modal.title"
private const val MODAL_NO_NEARBY_ORDERS_KEY = "layout.brand_page.proximity_insight.modal.no_nearby_orders"
private const val DISTANCE_MILES_KEY = "measurements.distance_miles_long"
private const val DISTANCE_KILOMETERS_KEY = "measurements.distance_kilometers_long"
private const val MODAL_EXCLUSIVITY_MESSAGE_KEY = "layout.brand_page.proximity_insight.modal.exclusivity.message"
private const val MODAL_EXCLUSIVITY_CTA_KEY = "layout.brand_page.proximity_insight.modal.exclusivity.cta"

private const val BANNER_ANALYTICS_IDENTIFIER = "proximityInsight"
private const val NO_NEARBY_ORDERS_ANALYTICS_IDENTIFIER = "proximityInsightNoNearbyOrders"
private const val EXCLUSIVITY_ANALYTICS_IDENTIFIER = "proximityInsightExclusivity"

private const val FALLBACK_BANNER_COLOR = "#F2F1EA"
private const val FALLBACK_BANNER_TEXT_COLOR = "#333333"
private const val BRAND_BANNER_TEXT_COLOR = "#FFFFFF"

private const val INLINE_CTA_SEPARATOR = " "

@Singleton
internal class BrandPageProximityInsightBannerFetcher @Inject constructor(
    private val proximityInsightDecisionResolver: ProximityInsightDecisionResolver,
    private val proximityInsightDecisionRecorder: ProximityInsightDecisionRecorder,
    private val proximityInsightBannerVisibilityResolver: ProximityInsightBannerVisibilityResolver,
    private val proximityInsightViewerProvider: ProximityInsightViewerProvider,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val brandStyleColorResolver: BrandStyleColorResolver,
    private val sessionDataProvider: SessionDataProvider,
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) {
    fun getBanner(brandToken: Token<BRAND>): BrandViewBannerResponse {
        val sessionData = sessionDataProvider.get() ?: return NO_BANNER
        val decision = proximityInsightDecisionResolver.resolve(brandToken, sessionData)
        proximityInsightDecisionRecorder.record(brandToken = brandToken, sessionData = sessionData, decision = decision)
        if (!decision.shouldFire) return NO_BANNER

        val insightCopy = resolveCopy(brandToken, decision) ?: return NO_BANNER

        if (!proximityInsightBannerVisibilityResolver.shouldShowBanner(decision, sessionData)) return NO_BANNER

        val openModalAction = openModalAction(
            insightCopy = insightCopy,
            exclusivitySection = if (decision.promoteExclusivity) {
                exclusivitySection(brandToken, insightCopy)
            } else {
                null
            },
        )

        val brandColor = brandStyleColorResolver.getBrandColorOrNull(brandToken)

        return BrandViewBannerResponse(
            bannerMessage = stringTranslator.get(BANNER_MESSAGE_KEY, mapOf("brandName" to insightCopy.brandName)),
            bannerCtaText = stringTranslator.get(LEARN_MORE_KEY),
            bannerColor = brandColor ?: FALLBACK_BANNER_COLOR,
            bannerTextColor = if (brandColor == null) FALLBACK_BANNER_TEXT_COLOR else BRAND_BANNER_TEXT_COLOR,
            analyticsIdentifier = BANNER_ANALYTICS_IDENTIFIER,
            bannerCtaAction = BannerCtaAction(openModalAction = openModalAction),
            settingToAssign = SHOW_BRAND_PAGE_PROXIMITY_INSIGHT_BANNER_260914.name,
        )
    }

    private fun resolveCopy(brandToken: Token<BRAND>, decision: ProximityInsightDecision): ProximityInsightCopy? {
        val searchRadiusKm = decision.searchRadiusKm ?: return null
        val country = proximityInsightViewerProvider.getViewerOrNull()?.country

        return ProximityInsightCopy(
            brandName = brandNameOrNull(brandToken) ?: return null,
            claimedRadius = ProximityInsightClaimedRadius.forCountry(searchRadiusKm, country) ?: return null,
            stalenessWindowMonths = decision.stalenessWindowMonths ?: return null,
        )
    }

    private fun brandNameOrNull(brandToken: Token<BRAND>): String? {
        return layoutEntitiesProvider.getLayoutBrandsByToken(setOf(brandToken))[brandToken]?.name
    }

    private fun openModalAction(
        insightCopy: ProximityInsightCopy,
        exclusivitySection: ContentSection?,
    ): OpenModalAction {
        val noNearbyOrders = stringTranslator.get(
            MODAL_NO_NEARBY_ORDERS_KEY,
            mapOf(
                "brandName" to insightCopy.brandName,
                "distance" to distancePhrase(insightCopy.claimedRadius),
                "months" to insightCopy.stalenessWindowMonths,
            ),
        )

        return OpenModalAction(
            title = stringTranslator.get(MODAL_TITLE_KEY, mapOf("brandName" to insightCopy.brandName)),
            contentSections = listOfNotNull(
                ContentSection(
                    segments = listOf(Segment(text = paragraph(noNearbyOrders))),
                    analyticsIdentifier = NO_NEARBY_ORDERS_ANALYTICS_IDENTIFIER,
                ),
                exclusivitySection,
            ),
        )
    }

    private fun exclusivitySection(brandToken: Token<BRAND>, insightCopy: ProximityInsightCopy): ContentSection {
        val message = stringTranslator.get(MODAL_EXCLUSIVITY_MESSAGE_KEY, mapOf("brandName" to insightCopy.brandName))

        return ContentSection(
            segments = listOf(
                Segment(text = paragraph(message + INLINE_CTA_SEPARATOR)),
                Segment(
                    cta = Cta(
                        button = ButtonUIElement(
                            variant = ButtonUIElement.ButtonVariant.PLAIN,
                            label = stringTranslator.get(MODAL_EXCLUSIVITY_CTA_KEY),
                        ),
                        ctaLink = urlFactoryBuilderProvider.get()
                            .build(viewOnTheWeb = true)
                            .exclusivityLandingPage(brandToken)
                            .toString(),
                    ),
                ),
            ),
            analyticsIdentifier = EXCLUSIVITY_ANALYTICS_IDENTIFIER,
        )
    }

    private fun distancePhrase(claimedRadius: ProximityInsightClaimedRadius): String {
        val key = when (claimedRadius.unit) {
            MILES -> DISTANCE_MILES_KEY
            KILOMETERS -> DISTANCE_KILOMETERS_KEY
        }
        return stringTranslator.get(
            key,
            mapOf(
                "count" to claimedRadius.amount,
                "formattedRadius" to claimedRadius.amount.toString(),
            ),
        )
    }

    private fun paragraph(content: String): RichText {
        return RichText(segments = listOf(RichTextSegment(content = content, type = TextStyleType.PARAGRAPH)))
    }
}

private data class ProximityInsightCopy(
    val brandName: String,
    val claimedRadius: ProximityInsightClaimedRadius,
    val stalenessWindowMonths: Int,
)
