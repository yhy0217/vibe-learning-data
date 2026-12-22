package com.faire.catalogs.products.search.indexer.calculators.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityMetricsQueries
import com.faire.catalogs.products.search.schemas.service.IndexableUpdateProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.data.ProductListingQualityIssueType
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Calculates all the *active* listing quality issue types for a product.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductListingQualityIssuesStateCalculator @Inject constructor() : IndexedProductStateCalculator {
    override fun calculate(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
    ): IndexableUpdateProduct {
        val listingQualityMetric = ProductListingQualityMetricsQueries.getOrNullByProductToken(session, dbProduct.token)
        val listingQualityIssues = listingQualityMetric
            ?.allIssues
            ?.filter { it.active }
            ?.map { it.productListingQualityIssueType } ?: listOf()

        return ListingQualityIssuesUpdateProduct(
            token = dbProduct.token.id,
            listingQualityIssues = listingQualityIssues,
        )
    }
}

/**
 * Represents the listing quality issue types for a product.
 */
internal data class ListingQualityIssuesUpdateProduct(
    override val token: String,
    val listingQualityIssues: List<ProductListingQualityIssueType>,
) : IndexableUpdateProduct(token) {
    override fun getFieldsToUpdate(): Map<String, Any?> = mapOf(
        IndexedProduct::listingQualityIssues.name to listingQualityIssues,
    )
}
