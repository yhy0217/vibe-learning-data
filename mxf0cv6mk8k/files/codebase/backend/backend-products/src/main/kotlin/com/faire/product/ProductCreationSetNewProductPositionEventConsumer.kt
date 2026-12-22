// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.products.ProductCreationEvent
import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CUSTOM_ARRANGEMENT)
internal class ProductCreationSetNewProductPositionEventConsumer @Inject internal constructor(
    private val transactor: Transactor,
    private val productArrangementManager: ProductArrangementManager,
) : BatchEventConsumer<ProductCreationEvent> {
    override fun consumeBatch(events: List<ProductCreationEvent>) {
        transactor.callPrimary { session ->
            // run in ASC order of event creation to set product position in order of most recently created at the top
            for (event in events.sortedBy { it.time }) {
                productArrangementManager.setNewProductPosition(
                    session = session,
                    brandToken = event.brandToken,
                    productToken = event.token,
                )
            }
        }
    }
}
