package com.faire.catalogs.products.search.indexer.calculators.service

import com.faire.catalogs.brand_product_tags.persistence.queries.CatalogsBrandProductTagRelationQueries
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.search.schemas.service.IndexableUpdateProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Calculates the product tags of a product.
 * Note that we store the product tag tokens instead of the tags texts themselves.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductTagsStateCalculator @Inject constructor() : IndexedProductStateCalculator {
    override fun calculate(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
    ): IndexableUpdateProduct {
        val productTagTokens = CatalogsBrandProductTagRelationQueries.findAllBrandProductTagTokensByProductToken(
            session = session,
            productToken = dbProduct.token,
        ).map { it.id }

        return ProductTagsUpdateProduct(
            token = dbProduct.token.id,
            brandProductTags = productTagTokens,
        )
    }
}

/**
 * Represents the product tag tokens of a product.
 */
internal data class ProductTagsUpdateProduct(
    override val token: String,
    val brandProductTags: List<String>,
) : IndexableUpdateProduct(token) {
    override fun getFieldsToUpdate(): Map<String, Any?> = mapOf(
        IndexedProduct::brandProductTags.name to brandProductTags,
    )
}
