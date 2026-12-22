package com.faire.recommendations.product.filter_applier

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.recommenders.product.filter_applier.LowQualityProductFilterApplier
import com.faire.search.scores.ProductDownrankScoreDataProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

class RealLowQualityProductFilterApplier(
    private val productDownrankScoreDataProvider: ProductDownrankScoreDataProvider,
    private val retailer: RecommenderRetailer?,
) : LowQualityProductFilterApplier {
    override fun filter(
        rawEntities: List<Token<PRODUCT>>,
    ): List<Token<PRODUCT>> {
        val retailerToken = retailer?.token
        // Filter low quality products
        val allProductsDownrankScore = productDownrankScoreDataProvider.get(
            rawEntities,
            retailerToken,
        )
        return rawEntities.filter { it !in allProductsDownrankScore }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val productDownrankScoreDataProvider: ProductDownrankScoreDataProvider,
    ) : LowQualityProductFilterApplier.Factory {
        override fun create(
            audience: RecommenderRetailer?,
            data: LowQualityProductFilterApplier.LowQualityProductFilterApplierData,
        ): LowQualityProductFilterApplier {
            return RealLowQualityProductFilterApplier(
                productDownrankScoreDataProvider = productDownrankScoreDataProvider,
                retailer = audience,
            )
        }
    }
}
