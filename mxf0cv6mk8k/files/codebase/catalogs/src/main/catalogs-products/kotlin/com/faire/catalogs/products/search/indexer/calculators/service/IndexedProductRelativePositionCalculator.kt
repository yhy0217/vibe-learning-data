package com.faire.catalogs.products.search.indexer.calculators.service

import com.faire.catalogs.persistence.arrangement.queries.ProductRelativePositionQueries
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.search.schemas.service.IndexableUpdateProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

/** Calculates [IndexedProduct.makerRelativePosition] for the brand's custom shop arrangement. */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductRelativePositionCalculator @Inject constructor() : IndexedProductStateCalculator {
    override fun calculate(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
    ): RelativePositionUpdateProduct {
        return RelativePositionUpdateProduct(
            token = dbProduct.token.id,
            makerRelativePosition = ProductRelativePositionQueries
                .singleOrNullByProductToken(session, dbProduct.token)
                ?.makerRelativePosition,
        )
    }
}

internal data class RelativePositionUpdateProduct(
    override val token: String,
    val makerRelativePosition: Long?,
) : IndexableUpdateProduct(token) {
    override fun getFieldsToUpdate(): Map<String, Any?> = mapOf(
        IndexedProduct::makerRelativePosition.name to makerRelativePosition,
    )
}
