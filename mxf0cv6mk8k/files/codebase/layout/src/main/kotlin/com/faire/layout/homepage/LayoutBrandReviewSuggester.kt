package com.faire.layout.homepage

import com.faire.brand.reviews.BrandReviewSuggester
import com.faire.brand.reviews.BrandReviewSuggester.BrandOrderInfo
import com.faire.brand.reviews.BrandReviewSuggester.PaginatedReviewableBrandOrders
import com.faire.brand.reviews.BrandReviewSuggester.PendingReviewBrandOrder
import com.faire.brand.reviews.BrandReviewSuggester.SortOrder
import com.faire.brand.reviews.CoreBrandReviewSettings.BRAND_REVIEW_MOBILE_BANNER_ORDER_LOOK_BACK_RANGE_IN_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.core.time.Clock
import com.faire.layout.persistence.BrandOrderQueries
import com.faire.layout.persistence.BrandReviewQueries
import com.faire.layout.persistence.BrandReviewRecommendationQueries
import com.faire.layout.persistence.LayoutBrandReviewBannerRecommendationRequestQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.ReviewableBrandOrder
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class LayoutBrandReviewSuggester @Inject constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val settings: Settings,
) : BrandReviewSuggester {
    override fun getSuggestedBrandOrdersForReview(
        retailerToken: Token<RETAILER>,
        numberOfOrders: Long,
        excludeBrandToken: Token<BRAND>?,
        deliveredAtStart: DateTime,
        deliveredAtEnd: DateTime?,
    ): List<ReviewableBrandOrder> {
        TODO("Not yet implemented")
    }

    override fun getSuggestedBrandOrdersForReviewPaginated(
        retailerToken: Token<RETAILER>,
        pageSize: Long,
        pageNumber: Long,
        sortOrder: SortOrder,
        brandToken: Token<BRAND>?,
        includeAllOrders: Boolean,
        includeDismissed: Boolean,
    ): PaginatedReviewableBrandOrders {
        TODO("Not yet implemented")
    }

    override fun getLatestBrandOrderDeliveredInWindowForReview(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>?,
        deliveredAtStart: DateTime,
        deliveredAtEnd: DateTime,
    ): BrandOrderInfo? {
        TODO("Not yet implemented")
    }

    override fun getSuggestedBrandOrderForMobileBanner(
        retailerToken: Token<RETAILER>,
    ): BrandOrderInfo? {
        return transactor.callReplicaReadOnly { session ->
            val lookBackWindow = settings.get(BRAND_REVIEW_MOBILE_BANNER_ORDER_LOOK_BACK_RANGE_IN_DAYS)
            val lookBackStart = lookBackWindow.start!!.toInt()
            val lookBackEnd = lookBackWindow.end!!.toInt()

            val deliveredAtStart = clock.currentDateTime().minusDays(lookBackStart)
            val deliveredAtEnd = clock.currentDateTime().minusDays(lookBackEnd)

            val recommendedBrandOrderTokens =
                BrandReviewRecommendationQueries.getActiveBrandOrderTokensForRetailer(session, retailerToken)
            if (recommendedBrandOrderTokens.isEmpty()) return@callReplicaReadOnly null

            val requestedBrandOrderTokens =
                LayoutBrandReviewBannerRecommendationRequestQueries.getRequestedBrandOrderTokens(
                    session,
                    recommendedBrandOrderTokens,
                )
            val eligibleTokens = recommendedBrandOrderTokens - requestedBrandOrderTokens
            if (eligibleTokens.isEmpty()) return@callReplicaReadOnly null

            val reviewedBrandOrderTokens = BrandReviewQueries.getReviewedBrandOrderTokens(session, eligibleTokens)
            val unreviewedTokens = eligibleTokens - reviewedBrandOrderTokens
            if (unreviewedTokens.isEmpty()) return@callReplicaReadOnly null

            val brandOrder = BrandOrderQueries.getLatestDeliveredInWindow(
                session = session,
                brandOrderTokens = unreviewedTokens,
                deliveredAtStart = deliveredAtStart,
                deliveredAtEnd = deliveredAtEnd,
            )

            brandOrder?.let { order ->
                BrandOrderInfo(
                    brandOrderToken = order.token,
                    brandToken = order.brandToken,
                    isVeryFirstOrderForBrand = order.veryFirstOrderForBrand ?: false,
                    deliveredAt = order.deliveredAt!!,
                )
            }
        }
    }

    override fun getTopRecommendedBrandOrderForBanner(
        retailerToken: Token<RETAILER>,
    ): PendingReviewBrandOrder? {
        TODO("Not yet implemented")
    }

    override fun getDeliveredBrandOrderTokensForReview(
        retailerToken: Token<RETAILER>,
        limit: Int,
        deliveredAtStart: DateTime,
        deliveredAtEnd: DateTime?,
    ): List<Token<BRAND_ORDER>> {
        TODO("Not yet implemented")
    }
}
