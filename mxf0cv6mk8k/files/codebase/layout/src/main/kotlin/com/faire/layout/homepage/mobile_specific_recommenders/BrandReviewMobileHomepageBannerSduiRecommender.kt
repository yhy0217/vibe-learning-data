package com.faire.layout.homepage.mobile_specific_recommenders

import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutServiceSetting.MIGRATE_BRAND_REVIEW_MOBILE_HOMEPAGE_BANNER_RECOMMENDER_260627
import com.faire.layout.components.BrandReviewBannerComponentFactory
import com.faire.layout.homepage.BrandReviewMobileHomepageBannerRecommendation
import com.faire.layout.homepage.BrandReviewMobileHomepageBannerRecommendationService
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.IdentifierBasedComponentRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.UserMilestone
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val TITLE_STRING_KEY = "layout.homepage_brand_review_request.title"

@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
class BrandReviewMobileHomepageBannerSduiRecommender @Inject internal constructor(
    private val recommendationService: BrandReviewMobileHomepageBannerRecommendationService,
    private val brandReviewBannerComponentFactory: BrandReviewBannerComponentFactory,
    private val layoutElementTranslator: LayoutElementTranslator,
    private val settings: Settings,
) : IdentifierBasedComponentRecommender<
    BrandReviewMobileHomepageBannerUpdatedData,
    BrandReviewMobileHomepageBannerUpdatedData,
    > {

    override fun generate(
        context: LayoutCalculatorContext,
        identifier: String,
    ): List<BrandReviewMobileHomepageBannerUpdatedData>? {
        val retailerToken = context.retailerToken ?: return null
        val recommendation = recommendationService.resolveRecommendation(retailerToken) ?: return null
        return listOf(recommendation.toUpdatedData(identifier))
    }

    override fun update(
        context: LayoutCompilerContext,
        data: BrandReviewMobileHomepageBannerUpdatedData,
    ): BrandReviewMobileHomepageBannerUpdatedData? {
        if (context.platform != LayoutElement.Platform.APP) return null
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return null
        if (!settings.get(retailerSessionData, MIGRATE_BRAND_REVIEW_MOBILE_HOMEPAGE_BANNER_RECOMMENDER_260627)) {
            return null
        }

        val recommendation = data.toRecommendation()
        return recommendationService.validateAndPrepareForRequest(context, recommendation)?.toUpdatedData(data.identifier)
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BrandReviewMobileHomepageBannerUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val title = layoutElementTranslator.get(TITLE_STRING_KEY, data.brandName)
        return listOf(
            brandReviewBannerComponentFactory.buildComponent(
                title = title,
                productImages = data.productImages,
                ctaLink = data.ctaLink,
                onClickEventName = data.onClickEventName!!,
                requestId = context.requestId,
                loggingData = data.loggingData,
                milestone = data.milestone,
            ),
        )
    }
}

data class BrandReviewMobileHomepageBannerUpdatedData(
    override val recommenderClassName: String,
    override val identifier: String?,
    override val onClickEventName: String?,
    override val type: ComponentType?,
    val brandOrderToken: String,
    val deliveredAtMillis: Long,
    val brandName: String,
    val productImages: List<Image>,
    val ctaLink: String,
    val loggingData: ComponentLoggingData?,
    val milestone: UserMilestone,
) : RecommenderData

private fun BrandReviewMobileHomepageBannerRecommendation.toUpdatedData(
    identifier: String?,
): BrandReviewMobileHomepageBannerUpdatedData {
    return BrandReviewMobileHomepageBannerUpdatedData(
        recommenderClassName = BrandReviewMobileHomepageBannerSduiRecommender::class.simpleName!!,
        identifier = identifier,
        onClickEventName = onClickEventName,
        type = ComponentType.BRAND_REVIEW_BANNER,
        brandOrderToken = brandOrderToken.id,
        deliveredAtMillis = deliveredAt.millis,
        brandName = brandName,
        productImages = productImages,
        ctaLink = ctaLink,
        loggingData = loggingData,
        milestone = milestone,
    )
}

private fun BrandReviewMobileHomepageBannerUpdatedData.toRecommendation(): BrandReviewMobileHomepageBannerRecommendation {
    return BrandReviewMobileHomepageBannerRecommendation(
        brandOrderToken = brandOrderToken.toToken<BRAND_ORDER>(),
        deliveredAt = deliveredAtMillis.toDateTime(),
        brandName = brandName,
        productImages = productImages,
        ctaLink = ctaLink,
        onClickEventName = onClickEventName!!,
        loggingData = loggingData,
        milestone = milestone,
    )
}
