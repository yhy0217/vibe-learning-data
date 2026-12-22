// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.products.ProductUpdateSourceEvent
import com.faire.core.event.SingleEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ProductLastUpdateSourceEventConsumer @Inject constructor(
    private val productLastUpdateSourceManager: ProductLastUpdateSourceManager,
) : SingleEventConsumer<ProductUpdateSourceEvent> {
    override fun consume(event: ProductUpdateSourceEvent) {
        productLastUpdateSourceManager.createOrUpdateForProduct(
            productToken = event.productToken,
            updatedByUserToken = event.source.createdByUserToken,
            updatedProductVersion = event.updatedProductVersion,
            updatedWith = event.source.createdWith,
            productUpdatedAt = event.productUpdatedAt,
        )
    }
}
