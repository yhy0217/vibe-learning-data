package com.faire.catalogs.products.search.indexer.calculators.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.queries.ProductDormantStatusQueries
import com.faire.catalogs.products.search.schemas.service.IndexableUpdateProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Calculates [IndexedProduct.isDormant] from `DbCatalogProductDormantStatus.isDormantEligible`.
 *
 * Emits the raw synced eligibility, not the composed user-facing dormant attribute: composition with
 * out-of-stock-ness happens at query time, where every consumer already constrains sale state, so the
 * document does not need recomputing on every sale-state change. A product with no dormant-status row is
 * not dormant and yields `false`.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductDormantStatusCalculator @Inject constructor() : IndexedProductStateCalculator {
    override fun calculate(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
    ): DormantStatusUpdateProduct {
        return DormantStatusUpdateProduct(
            token = dbProduct.token.id,
            isDormant = ProductDormantStatusQueries.findByTokenOrNull(session, dbProduct.token)?.isDormantEligible
                ?: false,
        )
    }
}

internal data class DormantStatusUpdateProduct(
    override val token: String,
    val isDormant: Boolean,
) : IndexableUpdateProduct(token) {
    override fun getFieldsToUpdate(): Map<String, Any?> = mapOf(
        IndexedProduct::isDormant.name to isDormant,
    )
}
