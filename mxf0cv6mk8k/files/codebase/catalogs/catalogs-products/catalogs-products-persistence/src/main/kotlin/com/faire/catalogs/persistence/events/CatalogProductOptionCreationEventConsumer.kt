package com.faire.catalogs.persistence.events

import com.faire.catalogs.products.ProductOptionCreationEvent
import com.faire.catalogs.products.service.ProductOptionCreationSourceCreator
import com.faire.core.event.SingleEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogProductOptionCreationEventConsumer @Inject internal constructor(
    private val productOptionCreationSourceCreator: ProductOptionCreationSourceCreator,
) : SingleEventConsumer<ProductOptionCreationEvent> {
    override fun consume(event: ProductOptionCreationEvent) {
        productOptionCreationSourceCreator.maybeCreateProductOptionCreationSourceIfNotExists(
            productOptionToken = event.token,
            createdAt = event.time,
            source = event.source,
        )
    }
}
