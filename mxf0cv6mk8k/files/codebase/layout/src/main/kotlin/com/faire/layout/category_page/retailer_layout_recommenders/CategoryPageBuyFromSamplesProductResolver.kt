package com.faire.layout.category_page.retailer_layout_recommenders

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.data.Category
import com.faire.proto.layout.LayoutRetailer
import com.faire.recommendations.GenericRecommender
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.recommendations.recommenders.product.fetcher.SuggestedProductWithSamplesFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * LayoutElement-free shared offline fetch for the category-page buy-from-samples carousel: returns
 * the ranked product tokens for a single food/beverage [Category], or null when fewer than
 * [MIN_PRODUCTS] are available.
 */
@Singleton
class CategoryPageBuyFromSamplesProductResolver @Inject internal constructor(
    private val genericProductTokenRecommenderFactory: GenericRecommender.Factory<Token<PRODUCT>>,
    private val suggestedProductWithSamplesFetcherFactory: SuggestedProductWithSamplesFetcher.Factory,
) {
    fun resolveProductTokens(
        retailer: LayoutRetailer,
        category: Category,
        sourceName: String,
    ): List<Token<PRODUCT>>? {
        val recommenderRetailer = RecommenderRetailer.fromLayoutRetailer(retailer)
        return genericProductTokenRecommenderFactory
            .create(retailer = recommenderRetailer, sourceName = sourceName)
            .getFromDataSources(
                listOf(
                    suggestedProductWithSamplesFetcherFactory.create(
                        audience = recommenderRetailer,
                        data = SuggestedProductWithSamplesFetcher.SuggestedProductWithSamplesFetcherData(
                            maxProducts = MAX_PRODUCTS * 2,
                            minProducts = MIN_PRODUCTS,
                            category = category,
                        ),
                    ),
                ),
            )
            .takeResults(
                MAX_PRODUCTS * 2,
                MIN_PRODUCTS,
            )
    }

    companion object {
        const val MIN_PRODUCTS = 1
        const val MAX_PRODUCTS = 25
    }
}
