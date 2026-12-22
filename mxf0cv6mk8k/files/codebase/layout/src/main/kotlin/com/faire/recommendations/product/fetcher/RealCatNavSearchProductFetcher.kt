package com.faire.recommendations.product.fetcher

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.migrating.ProductCarouselFetcher
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.recommenders.product.fetcher.CatNavSearchProductFetcher
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

class RealCatNavSearchProductFetcher(
    private val productCarouselFetcherProvider: Provider<ProductCarouselFetcher>,
    private val retailer: RecommenderRetailer,
    private val categoryPathIdentifier: String,
    private val filterKeys: List<String>,
) : CatNavSearchProductFetcher {
    override fun fetchDataSource(
        sourceName: String,
    ): List<Token<PRODUCT>> {
        val productCarouselFetcher = productCarouselFetcherProvider.get()
        return productCarouselFetcher.catnavSearchProductTokens(
            pathIdentifier = categoryPathIdentifier,
            filterKeys = filterKeys,
            retailerToken = retailer.token.id,
        )
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val productCarouselFetcherProvider: Provider<ProductCarouselFetcher>,
    ) : CatNavSearchProductFetcher.Factory {
        override fun create(
            audience: RecommenderRetailer,
            data: CatNavSearchProductFetcher.CatNavSearchProductFetcherData,
        ): CatNavSearchProductFetcher {
            return RealCatNavSearchProductFetcher(
                productCarouselFetcherProvider = productCarouselFetcherProvider,
                retailer = audience,
                categoryPathIdentifier = data.categoryPathIdentifier,
                filterKeys = data.filterKeys,
            )
        }
    }
}
