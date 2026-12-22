package com.faire.layout.homepage

import com.faire.brand.reviews.BrandReviewSuggester
import com.faire.brand.reviews.BrandReviewSuggester.BrandOrderInfo
import com.faire.brand.reviews.CoreBrandReviewSettings.BRAND_REVIEW_MOBILE_BANNER_ORDER_LOOK_BACK_RANGE_IN_DAYS
import com.faire.brand.reviews.CoreBrandReviewSettings.BRAND_REVIEW_MOBILE_BANNER_RECOMMENDATION_COOLDOWN_IN_SECONDS
import com.faire.brand.reviews.recommendations.ReviewRecommendationRequestRateLimiter
import com.faire.brand.reviews.recommendations.ReviewRecommendationRequestType.MOBILE_HOMEPAGE_BANNER
import com.faire.brand.reviews.reviewForBrandOrder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.toDateTime
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.WriteModeAdjudicator
import com.faire.core.time.Clock
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.Image
import com.faire.proto.data.ReviewFormSource
import com.faire.proto.data.UserMilestone
import com.faire.proto.data.UserMilestone.RetailerMilestone.BRAND_REVIEW_SUGGESTION_MOBILE_BANNER_SEEN
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val MAX_BANNER_VIEWS = 3

@Singleton
class BrandReviewMobileHomepageBannerRecommendationService @Inject internal constructor(
    private val brandReviewSuggester: BrandReviewSuggester,
    private val settings: Settings,
    private val urlFactoryBuilder: UrlFactory.Builder.Provider,
    private val clock: Clock,
    private val rateLimiter: ReviewRecommendationRequestRateLimiter,
    private val userMilestonesService: LeanUserMilestonesService,
    private val dataFetcher: BrandReviewBannerDataFetcher,
    private val sessionDataProvider: SessionDataProvider,
    private val writeModeAdjudicator: WriteModeAdjudicator,
) {
    fun resolveRecommendation(retailerToken: Token<RETAILER>): BrandReviewMobileHomepageBannerRecommendation? {
        val currentOrderRecommendation = getCurrentOrderRecommendation(retailerToken)
            ?: return generateNewRecommendation(retailerToken)

        val bannerSeenDetails = getBannerSeenMilestoneDetails(retailerToken)
        val cooldownInSeconds = settings.get(BRAND_REVIEW_MOBILE_BANNER_RECOMMENDATION_COOLDOWN_IN_SECONDS)
        val nextRecommendationDay = clock.currentDateTime().minusSeconds(cooldownInSeconds.toInt())

        if (shouldRefreshBanner(bannerSeenDetails, nextRecommendationDay)) {
            return generateNewRecommendation(retailerToken)
        }

        val validBrandOrderDetails = getValidBrandOrderDetails(currentOrderRecommendation.brandOrderToken)
        if (validBrandOrderDetails == null) {
            return if (bannerSeenDetails.lastViewAt == null || bannerSeenDetails.lastViewAt.isBefore(nextRecommendationDay)) {
                generateNewRecommendation(retailerToken)
            } else {
                null
            }
        }

        return buildRecommendation(currentOrderRecommendation, validBrandOrderDetails)
    }

    fun validateAndPrepareForRequest(
        context: LayoutCompilerContext,
        recommendation: BrandReviewMobileHomepageBannerRecommendation,
    ): BrandReviewMobileHomepageBannerRecommendation? {
        if (!validateAndPrepareForRequest(
                context = context,
                brandOrderToken = recommendation.brandOrderToken,
                deliveredAt = recommendation.deliveredAt,
            )
        ) {
            return null
        }

        return recommendation
    }

    fun validateAndPrepareForRequest(
        context: LayoutCompilerContext,
        brandOrderToken: Token<BRAND_ORDER>,
        deliveredAt: DateTime,
    ): Boolean {
        if (dataFetcher.isOrderAlreadyReviewed(brandOrderToken) || isOrderStale(deliveredAt)) {
            return false
        }

        val bannerSeenDetails = getBannerSeenMilestoneDetails(context.retailerToken)
        val cooldownInSeconds = settings.get(BRAND_REVIEW_MOBILE_BANNER_RECOMMENDATION_COOLDOWN_IN_SECONDS)
        val nextRecommendationDay = clock.currentDateTime().minusSeconds(cooldownInSeconds.toInt())
        if (isInCooldown(bannerSeenDetails, nextRecommendationDay)) {
            return false
        }

        val isNewBanner = getCurrentOrderRecommendation(context.retailerToken)?.brandOrderToken != brandOrderToken
        if (isNewBanner) {
            val skipWrites = sessionDataProvider.get()?.isImpersonating == true && writeModeAdjudicator.isReadOnly()
            if (!skipWrites) {
                resetBannerSeenTimes(context.retailerToken)
                recordRequestIfNewRecommendation(context.retailerToken, brandOrderToken)
            }
        } else if (bannerSeenDetails.count >= MAX_BANNER_VIEWS) {
            return false
        }

        return true
    }

    fun buildRecommendation(brandOrderInfo: BrandOrderInfo): BrandReviewMobileHomepageBannerRecommendation {
        val details = dataFetcher.getBrandOrderDetails(brandOrderInfo.brandOrderToken)
        return buildRecommendation(brandOrderInfo, details)
    }

    private fun buildRecommendation(
        brandOrderInfo: BrandOrderInfo,
        details: BrandReviewBannerDataFetcher.BrandOrderDetails,
    ): BrandReviewMobileHomepageBannerRecommendation {
        return buildRecommendation(
            brandOrderToken = brandOrderInfo.brandOrderToken,
            deliveredAt = brandOrderInfo.deliveredAt,
            brandName = details.brandName,
            productImages = details.productImages,
        )
    }

    private fun buildRecommendation(
        brandOrderToken: Token<BRAND_ORDER>,
        deliveredAt: DateTime,
        brandName: String,
        productImages: List<Image>,
    ): BrandReviewMobileHomepageBannerRecommendation {
        val urlFactory = urlFactoryBuilder.get().build(viewOnTheWeb = true)
        val ctaLink = urlFactory.reviewForBrandOrder(
            brandOrderToken = brandOrderToken,
            source = ReviewFormSource.Source.MOBILE_HOMEPAGE_BANNER,
        ).toString()

        return BrandReviewMobileHomepageBannerRecommendation(
            brandOrderToken = brandOrderToken,
            deliveredAt = deliveredAt,
            brandName = brandName,
            productImages = productImages,
            ctaLink = ctaLink,
            onClickEventName = OnClickEventNames.BRAND_REVIEW_REQUESTS,
            loggingData = ComponentLoggingData(
                componentContainerDefinition = null, // Doesn't contain product or brand tiles
            ),
            milestone = UserMilestone(retailerMilestone = BRAND_REVIEW_SUGGESTION_MOBILE_BANNER_SEEN),
        )
    }

    private fun generateNewRecommendation(
        retailerToken: Token<RETAILER>,
    ): BrandReviewMobileHomepageBannerRecommendation? {
        val recommendedBrandOrder = getRecommendedBrandOrder(retailerToken) ?: return null
        return buildRecommendation(recommendedBrandOrder)
    }

    private fun getRecommendedBrandOrder(retailerToken: Token<RETAILER>): BrandOrderInfo? {
        return brandReviewSuggester.getSuggestedBrandOrderForMobileBanner(retailerToken)
    }

    private fun getCurrentOrderRecommendation(retailerToken: Token<RETAILER>): BrandOrderInfo? {
        return rateLimiter.getLatestBrandOrderRequestSentToRetailer(
            retailerToken = retailerToken,
            type = MOBILE_HOMEPAGE_BANNER,
        )
    }

    private fun getBannerSeenMilestoneDetails(retailerToken: Token<RETAILER>): BannerSeenDetails {
        val milestone = userMilestonesService.getRetailerMilestoneWithMaxCount(
            retailerToken = retailerToken,
            retailerMilestone = BRAND_REVIEW_SUGGESTION_MOBILE_BANNER_SEEN,
        )

        return BannerSeenDetails(
            count = milestone?.count?.toInt() ?: 0,
            lastViewAt = milestone?.updatedAt?.toDateTime(),
        )
    }

    private fun resetBannerSeenTimes(retailerToken: Token<RETAILER>) {
        val userTokens = dataFetcher.getUserTokensBelongingToRetailer(retailerToken)

        for (userToken in userTokens) {
            userMilestonesService.resetMilestoneCount(
                userToken = userToken,
                milestone = UserMilestone(retailerMilestone = BRAND_REVIEW_SUGGESTION_MOBILE_BANNER_SEEN),
            )
        }
    }

    private fun recordRequestIfNewRecommendation(
        retailerToken: Token<RETAILER>,
        brandOrderToken: Token<BRAND_ORDER>,
    ) {
        if (!rateLimiter.hasRequestBeenSentForBrandOrder(brandOrderToken, MOBILE_HOMEPAGE_BANNER)) {
            rateLimiter.recordRequest(
                retailerToken = retailerToken,
                brandOrderToken = brandOrderToken,
                type = MOBILE_HOMEPAGE_BANNER,
                sentAt = clock.currentDateTime(),
            )
        }
    }

    private fun shouldRefreshBanner(bannerSeenDetails: BannerSeenDetails, nextRecommendationDay: DateTime): Boolean {
        return bannerSeenDetails.count >= MAX_BANNER_VIEWS && bannerSeenDetails.lastViewAt!!.isBefore(nextRecommendationDay)
    }

    private fun isInCooldown(bannerSeenDetails: BannerSeenDetails, nextRecommendationDay: DateTime): Boolean {
        val lastViewAt = bannerSeenDetails.lastViewAt ?: return false
        return bannerSeenDetails.count >= MAX_BANNER_VIEWS && !lastViewAt.isBefore(nextRecommendationDay)
    }

    private fun isOrderStale(orderDeliveredAt: DateTime): Boolean {
        val lookBackWindow = settings.get(BRAND_REVIEW_MOBILE_BANNER_ORDER_LOOK_BACK_RANGE_IN_DAYS)
        val deliveredAtCutoff = clock.currentDateTime().minusDays(lookBackWindow.start!!.toInt())

        return orderDeliveredAt.millis < deliveredAtCutoff.millis
    }

    private fun getValidBrandOrderDetails(
        brandOrderToken: Token<BRAND_ORDER>,
    ): BrandReviewBannerDataFetcher.BrandOrderDetails? {
        if (dataFetcher.isOrderAlreadyReviewed(brandOrderToken)) {
            return null
        }

        val details = dataFetcher.getBrandOrderDetails(brandOrderToken)
        val deliveredAt = details.deliveredAt

        if (deliveredAt == null || isOrderStale(deliveredAt)) {
            return null
        }

        return details
    }

    private data class BannerSeenDetails(
        val count: Int,
        val lastViewAt: DateTime?,
    )
}

data class BrandReviewMobileHomepageBannerRecommendation(
    val brandOrderToken: Token<BRAND_ORDER>,
    val deliveredAt: DateTime,
    val brandName: String,
    val productImages: List<Image>,
    val ctaLink: String,
    val onClickEventName: String,
    val loggingData: ComponentLoggingData?,
    val milestone: UserMilestone,
)
