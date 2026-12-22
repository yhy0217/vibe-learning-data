package com.faire.catalogs.products.search.indexer.service

import com.faire.catalogs.brand.safety.queries.CatalogsInternalProductReviewQueries
import com.faire.catalogs.persistence.delisting.queries.AdminDelistedProductQueries
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Calculates the [isSearchable] state for a product, which determines if product itself is searchable.
 * It is determined by if the product is
 * - deleted
 * - delisted
 * - considered to be counterfeited
 *
 * Every lookup runs in the caller's [ReadSession], so the same rule can be evaluated inside a product write
 * transaction (for the build-from-proto index document) and in the calculators' post-commit read.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class SearchableIndexedProductCalculator @Inject constructor() {
    fun isProductSearchable(session: ReadSession, dbProduct: DbCatalogProduct): Boolean {
        if (dbProduct.states.isDeleted) return false

        val isDelisted = AdminDelistedProductQueries.isProductDelisted(session, dbProduct.token)
        val isCounterfeit = dbProduct.states.lifecycleState == Product.LifecycleState.UNPUBLISHED &&
            CatalogsInternalProductReviewQueries.hasUnpublishedAndHiddenProductReview(session, dbProduct.token)

        return !isDelisted && !isCounterfeit
    }
}
