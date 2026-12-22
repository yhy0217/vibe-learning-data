package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.recommendations.product.GenericProductTokenRecommender
import com.faire.recommendations.recommenders.product.filter_applier.IneligiblePreorderProductFilterApplier
import com.faire.recommendations.recommenders.product.filter_applier.RetailerRestrictionsProductFilterApplier
import com.faire.recommendations.recommenders.product.ranker_applier.RealTimeMiniBrandShopProductRankerApplier
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Filters and ranks the products of a product-based collection for the product-page mini-shop collection carousel.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
internal class ProductPageMiniShopCollectionProductRanker @Inject constructor(
    private val wireCache: WireCache,
    private val genericProductTokenRecommenderFactory: GenericProductTokenRecommender.Factory,
    private val ineligiblePreorderProductFilterApplierFactory: IneligiblePreorderProductFilterApplier.Factory,
    private val retailerRestrictionsProductFilterApplierFactory: RetailerRestrictionsProductFilterApplier.Factory,
    private val realTimeMiniBrandShopProductRankerApplierFactory: RealTimeMiniBrandShopProductRankerApplier.Factory,
) {
    fun rank(
        sourceProductToken: Token<PRODUCT>,
        collectionProductTokens: List<Token<PRODUCT>>,
        retailerToken: Token<RETAILER>?,
        brandToken: Token<BRAND>,
        maxProducts: Int,
        minProducts: Int,
        requestId: String,
        sourceName: String,
    ): List<Token<PRODUCT>> {
        val retailer = retailerToken?.let { wireCache.getRetailer(it) }
        val recommenderRetailer = retailer?.let { RecommenderRetailer.fromLayoutRetailer(it) }

        return genericProductTokenRecommenderFactory
            .create(
                retailer = recommenderRetailer,
                sourceName = sourceName,
                initialEntities = collectionProductTokens,
            )
            .filterWith(
                listOf(
                    ineligiblePreorderProductFilterApplierFactory.create(
                        audience = recommenderRetailer,
                        data = IneligiblePreorderProductFilterApplier.IneligiblePreorderProductFilterApplierData(
                            brandToken = brandToken,
                        ),
                    ),
                    retailerRestrictionsProductFilterApplierFactory.create(
                        audience = recommenderRetailer,
                        data = RetailerRestrictionsProductFilterApplier.RetailerRestrictionsProductFilterApplierData(),
                    ),
                ),
            )
            .rankWith(
                realTimeMiniBrandShopProductRankerApplierFactory.create(
                    audience = Unit,
                    data = RealTimeMiniBrandShopProductRankerApplier.RealTimeMiniBrandShopProductRankerApplierData(
                        sourceProductToken = sourceProductToken,
                        requestId = requestId,
                        maxResultsToTake = maxProducts,
                    ),
                ),
            )
            .takeResults(minResult = minProducts, maxResult = maxProducts) ?: listOf()
    }
}
