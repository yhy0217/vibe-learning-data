package com.faire.catalogs.products.search.indexer.calculators.service

// import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.products.search.schemas.service.IndexableUpdateProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Calculates the list of *applied* listing quality recommendation types for a given product.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductListingQualityRecommendationsStateCalculator @Inject constructor() :
    IndexedProductStateCalculator {
    override fun calculate(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
    ): IndexableUpdateProduct {
        val recommendationTypes = ProductListingQualityRecommendationQueries.findAllRecommendationTypesByProductToken(
            session = session,
            productToken = dbProduct.token,
            recommendationState = ProductListingQualityRecommendationState.APPLIED,
        )

        return ListingQualityRecommendationsUpdateProduct(
            token = dbProduct.token.id,
            listingQualityRecommendations = recommendationTypes,
        )
    }
}

/**
 * Represents listing quality recommendations for a product.
 */
internal data class ListingQualityRecommendationsUpdateProduct(
    override val token: String,
    val listingQualityRecommendations: List<ProductListingQualityRecommendation.Type>,
) : IndexableUpdateProduct(token) {
    override fun getFieldsToUpdate(): Map<String, Any?> = mapOf(
        IndexedProduct::listingQualityRecommendations.name to listingQualityRecommendations,
    )
}
