package com.faire.recommendations.product.fetcher

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.runIfNotNull
import com.faire.product.ProductRecommendationHelper
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.recommenders.product.fetcher.RecentlyEngagedProductFetcher
import com.faire.retailers.pre_signup_activities.RetailerPreSignUpActivity
import jakarta.inject.Inject
import jakarta.inject.Singleton

class RealRecentlyEngagedProductFetcher(
    private val productRecommendationHelper: ProductRecommendationHelper,
    private val retailer: RecommenderRetailer,
    private val lookBackDays: Int,
    private val maxResultsFromEachSource: Int,
    private val retailerPreSignUpActivity: RetailerPreSignUpActivity?,
    private val maxProducts: Int,
) : RecentlyEngagedProductFetcher {
    override fun fetchDataSource(
        sourceName: String,
    ): List<Token<PRODUCT>> {
        return productRecommendationHelper.getRecentlyEngagedProducts(
            retailer = retailer,
            lookBackDays = lookBackDays,
            maxResultsFromEachSource = maxResultsFromEachSource,
            retailerPreSignUpActivity = retailerPreSignUpActivity,
        ).runIfNotNull(maxProducts) {
            take(it)
        }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val productRecommendationHelper: ProductRecommendationHelper,
    ) : RecentlyEngagedProductFetcher.Factory {
        override fun create(
            audience: RecommenderRetailer,
            data: RecentlyEngagedProductFetcher.RecentlyEngagedProductFetcherData,
        ): RecentlyEngagedProductFetcher {
            return RealRecentlyEngagedProductFetcher(
                productRecommendationHelper = productRecommendationHelper,
                retailer = audience,
                lookBackDays = data.lookBackDays,
                maxResultsFromEachSource = data.maxResultsFromEachSource,
                retailerPreSignUpActivity = data.retailerPreSignUpActivity,
                maxProducts = data.maxProducts,
            )
        }
    }
}
