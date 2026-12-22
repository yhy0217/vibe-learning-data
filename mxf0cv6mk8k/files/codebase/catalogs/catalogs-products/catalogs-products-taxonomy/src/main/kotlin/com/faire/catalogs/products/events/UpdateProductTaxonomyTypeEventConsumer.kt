package com.faire.catalogs.products.events

import com.faire.catalogs.products.taxonomy.api.ProductTaxonomyTypeUpdater
import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.OwningBrandCache
import com.faire.products.UpdateProductTaxonomyTypeEvent
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Consume events to update taxonomy types on products.
 */
@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class UpdateProductTaxonomyTypeEventConsumer @Inject constructor(
    private val transactor: Transactor,
    private val owningBrandCache: OwningBrandCache,
    private val productTaxonomyTypeUpdater: ProductTaxonomyTypeUpdater,
) : BatchEventConsumer<UpdateProductTaxonomyTypeEvent> {

    override fun consumeBatch(events: List<UpdateProductTaxonomyTypeEvent>) {
        val productTokens = events.map { it.productToken }
        val owningBrandByProducts = owningBrandCache.getOwningBrands(productTokens)
        val productTokensInSource = owningBrandByProducts.keys
        val eventsWithProductInSourceService = events.filter { it.productToken in productTokensInSource }

        transactor.runOnChunkedList(eventsWithProductInSourceService) { session, event ->
            productTaxonomyTypeUpdater.updateTaxonomyType(
                session = session,
                productToken = event.productToken,
                newTaxonomyTypeToken = event.newTaxonomyTypeToken,
                taxonomyTypeSourceStatus = event.taxonomyTypeSourceStatus,
            )
        }
    }
}
