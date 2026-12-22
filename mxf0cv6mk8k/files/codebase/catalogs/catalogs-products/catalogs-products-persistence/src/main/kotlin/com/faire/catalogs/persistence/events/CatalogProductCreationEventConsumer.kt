package com.faire.catalogs.persistence.events

import com.faire.catalogs.products.ProductCreationEvent
import com.faire.catalogs.products.service.ProductCreationSourceCreator
import com.faire.core.event.SingleEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogProductCreationEventConsumer @Inject internal constructor(
    private val productCreationSourceCreator: ProductCreationSourceCreator,
) : SingleEventConsumer<ProductCreationEvent> {
    override fun consume(event: ProductCreationEvent) {
        productCreationSourceCreator.maybeCreateProductCreationSourceIfNotExists(
            productToken = event.token,
            brandToken = event.brandToken,
            createdAt = event.time,
            source = event.source,
        )
    }
}
