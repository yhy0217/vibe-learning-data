package com.faire.catalogs.products.search.indexer.calculators.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.product_based_collections.queries.ProductBasedCollectionItemQueries
import com.faire.catalogs.products.search.schemas.service.IndexableUpdateProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Calculates the product-based collection tokens associated with a product.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductCollectionsCalculator @Inject constructor() : IndexedProductStateCalculator {
    override fun calculate(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
    ): IndexableUpdateProduct {
        val productBasedCollectionTokens = ProductBasedCollectionItemQueries.findAllByProductToken(
            session = session,
            productToken = dbProduct.token,
        ).map { it.productBasedCollectionToken.id }

        return CollectionsUpdateProduct(
            token = dbProduct.token.id,
            productBasedCollectionTokens = productBasedCollectionTokens,
        )
    }
}

/**
 * Represents the product-based collection tokens of an indexed product.
 */
internal data class CollectionsUpdateProduct(
    override val token: String,
    val productBasedCollectionTokens: List<String>,
) : IndexableUpdateProduct(token) {
    override fun getFieldsToUpdate(): Map<String, Any?> = mapOf(
        IndexedProduct::productBasedCollectionTokens.name to productBasedCollectionTokens,
    )
}
