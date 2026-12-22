package com.faire.catalogs.products.search.indexer.calculators.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.queries.ProductPublishReadinessQueries
import com.faire.catalogs.products.search.schemas.service.IndexableUpdateProduct
import com.faire.catalogs.products.search.schemas.service.IndexedProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.data.Product.LifecycleState.DRAFT
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Calculates [IndexedProduct.isReadyToPublish] from the draft's `product_publish_readiness` row. A product that isn't
 * a draft, or a draft whose readiness hasn't been computed yet, yields `null`.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class IndexedProductPublishReadinessCalculator @Inject constructor() : IndexedProductStateCalculator {
    override fun calculate(
        session: ReadSession,
        dbProduct: DbCatalogProduct,
    ): PublishReadinessUpdateProduct {
        val isReadyToPublish = if (dbProduct.states.lifecycleState == DRAFT) {
            ProductPublishReadinessQueries.findByTokenOrNull(session, dbProduct.token)?.isReadyToPublish
        } else {
            null
        }
        return PublishReadinessUpdateProduct(token = dbProduct.token.id, isReadyToPublish = isReadyToPublish)
    }
}

internal data class PublishReadinessUpdateProduct(
    override val token: String,
    val isReadyToPublish: Boolean?,
) : IndexableUpdateProduct(token) {
    override fun getFieldsToUpdate(): Map<String, Any?> = mapOf(
        IndexedProduct::isReadyToPublish.name to isReadyToPublish,
    )
}
