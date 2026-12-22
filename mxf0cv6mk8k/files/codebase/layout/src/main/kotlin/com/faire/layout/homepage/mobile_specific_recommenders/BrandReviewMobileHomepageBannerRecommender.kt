package com.faire.layout.homepage.mobile_specific_recommenders

import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutServiceSetting.MIGRATE_BRAND_REVIEW_MOBILE_HOMEPAGE_BANNER_RECOMMENDER_260627
import com.faire.layout.homepage.BrandReviewMobileHomepageBannerRecommendation
import com.faire.layout.homepage.BrandReviewMobileHomepageBannerRecommendationService
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.server_driven_ui_converters.SDUISingleComponentCustomConvertibleRecommender
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.IdentifierBasedLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.BrandReviewBannerComponent
import com.faire.proto.data.Component
import com.faire.proto.data.DeliveredBrandOrder
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.MilestoneInteraction.InteractionType.RECORD_UPON_SEEN
import com.faire.proto.data.LayoutElement.Platform.APP
import com.faire.proto.data.LayoutElementData
import com.faire.settings.Settings
import com.squareup.wire.Message
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.KClass

private const val TITLE_STRING_KEY = "layout.homepage_brand_review_request.title"

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
class BrandReviewMobileHomepageBannerRecommender @Inject internal constructor(
    private val recommendationService: BrandReviewMobileHomepageBannerRecommendationService,
    private val layoutElementTranslator: LayoutElementTranslator,
    private val settings: Settings,
) : IdentifierBasedLayoutRecommender(), SDUISingleComponentCustomConvertibleRecommender {
    override val config = RecommenderConfig(shuffleTokens = true)

    @Trace
    override fun recommend(context: LayoutCalculatorContext, identifier: String?): List<LayoutElement> {
        val retailerToken = context.retailerToken ?: return listOf()
        val recommendation = recommendationService.resolveRecommendation(retailerToken) ?: return listOf()

        return listOf(toLayoutElement(recommendation))
    }

    override fun getConvertedSDUIComponentClass(layoutElement: LayoutElement): KClass<out Message<*, Nothing>> {
        return BrandReviewBannerComponent::class
    }

    override fun finalizeSDUIComponent(
        conversionInput: LayoutElementConversionInput,
        baseComponent: Component,
    ): Component {
        return baseComponent
    }

    override fun updateOrRemoveElement(context: LayoutCompilerContext, layoutElement: LayoutElement): LayoutElement? {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData)
        if (retailerSessionData != null &&
            settings.get(retailerSessionData, MIGRATE_BRAND_REVIEW_MOBILE_HOMEPAGE_BANNER_RECOMMENDER_260627)
        ) {
            return null
        }

        val deliveredBrandOrder = layoutElement
            .layoutElementData
            .singleOrNull()
            ?.deliveredBrandOrder
            ?: return null

        if (!recommendationService.validateAndPrepareForRequest(
                context = context,
                brandOrderToken = deliveredBrandOrder.brandOrderToken!!.toToken<BRAND_ORDER>(),
                deliveredAt = deliveredBrandOrder.deliveredAt!!.toDateTime(),
            )
        ) {
            return null
        }

        return super.updateOrRemoveElement(context, layoutElement)
    }

    private fun toLayoutElement(recommendation: BrandReviewMobileHomepageBannerRecommendation): LayoutElement {
        return LayoutElement(
            onClickEventName = recommendation.onClickEventName,
            type = LayoutElement.Type.BRAND_REVIEW_BANNER,
            mainText = layoutElementTranslator.get(TITLE_STRING_KEY, recommendation.brandName),
            loggingData = recommendation.loggingData,
            ctaLink = recommendation.ctaLink,
            platform = APP,
            tokens = listOf(recommendation.brandOrderToken.id),
            milestoneInteraction = LayoutElement.MilestoneInteraction(
                userMilestone = recommendation.milestone,
                type = RECORD_UPON_SEEN,
            ),
            images = recommendation.productImages,
            layoutElementData = listOf(
                LayoutElementData(
                    deliveredBrandOrder = DeliveredBrandOrder(
                        brandOrderToken = recommendation.brandOrderToken.id,
                        deliveredAt = recommendation.deliveredAt.millis,
                    ),
                ),
            ),
        )
    }
}
