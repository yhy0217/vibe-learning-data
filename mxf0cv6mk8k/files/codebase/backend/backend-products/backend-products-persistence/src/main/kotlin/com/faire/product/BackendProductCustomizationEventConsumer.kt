// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCTS)
internal class BackendProductCustomizationEventConsumer @Inject constructor() :
    BatchReplicatedExposedEntityEventConsumer<
        DbBackendProductCustomization,
        ProductCustomizationEvent,
        PRODUCT_CUSTOMIZATION,
        >()
