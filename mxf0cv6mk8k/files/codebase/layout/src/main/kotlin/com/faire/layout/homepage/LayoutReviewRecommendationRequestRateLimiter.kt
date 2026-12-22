package com.faire.layout.homepage

import com.faire.brand.reviews.BrandReviewSuggester.BrandOrderInfo
import com.faire.brand.reviews.recommendations.ReviewRecommendationRequestRateLimiter
import com.faire.brand.reviews.recommendations.ReviewRecommendationRequestType
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.WriteModeAdjudicator
import com.faire.layout.LayoutServiceSetting.ENABLE_BRAND_REVIEW_BANNER_RECOMMENDER_WRITES_BY_RETAILER_260507
import com.faire.layout.persistence.BrandOrderQueries
import com.faire.layout.persistence.DbLayoutBrandReviewBannerRecommendationRequest
import com.faire.layout.persistence.LayoutBrandReviewBannerRecommendationRequestQueries
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class LayoutReviewRecommendationRequestRateLimiter @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val factory: DbLayoutBrandReviewBannerRecommendationRequest.Factory,
    private val sessionDataProvider: SessionDataProvider,
    private val writeModeAdjudicator: WriteModeAdjudicator,
) :
    ReviewRecommendationRequestRateLimiter {
    override fun recordRequest(
        retailerToken: Token<RETAILER>,
        brandOrderToken: Token<BRAND_ORDER>,
        type: ReviewRecommendationRequestType,
        sentAt: DateTime,
    ) {
        if (sessionDataProvider.get()?.isImpersonating == true && writeModeAdjudicator.isReadOnly()) {
            return
        }
        // TODO(zhougaox): Clean this up once we are ready to enable the recommender writes to monolith.
        if (!settings.get(
                identifier = retailerToken,
                setting = ENABLE_BRAND_REVIEW_BANNER_RECOMMENDER_WRITES_BY_RETAILER_260507,
            )
        ) {
            return
        }
        transactor.callPrimary { session ->
            factory.create(
                session = session,
                retailerToken = retailerToken,
                brandOrderToken = brandOrderToken,
                type = type,
                sentAt = sentAt,
            )
        }
    }

    override fun shouldSendRequest(
        retailerToken: Token<RETAILER>,
        type: ReviewRecommendationRequestType,
    ): Boolean {
        TODO("Not yet implemented")
    }

    override fun hasRequestBeenSentForBrandOrder(
        brandOrderToken: Token<BRAND_ORDER>,
        type: ReviewRecommendationRequestType,
    ): Boolean {
        return transactor.callReplicaReadOnly { session ->
            LayoutBrandReviewBannerRecommendationRequestQueries.hasRequestBeenSentForBrandOrder(
                session,
                brandOrderToken,
                type,
            )
        }
    }

    override fun getLatestBrandOrderRequestSentToRetailer(
        retailerToken: Token<RETAILER>,
        type: ReviewRecommendationRequestType,
    ): BrandOrderInfo? {
        return transactor.callReplicaReadOnly { session ->
            val brandOrderToken = LayoutBrandReviewBannerRecommendationRequestQueries
                .getLatestBrandOrderTokenForRetailer(session, retailerToken, type)
                ?: return@callReplicaReadOnly null
            val brandOrder = BrandOrderQueries.findByTokenOrNull(session, brandOrderToken)
                ?: return@callReplicaReadOnly null

            BrandOrderInfo(
                brandOrderToken = brandOrder.token,
                brandToken = brandOrder.brandToken,
                isVeryFirstOrderForBrand = brandOrder.veryFirstOrderForBrand ?: false,
                deliveredAt = brandOrder.deliveredAt!!,
            )
        }
    }
}
