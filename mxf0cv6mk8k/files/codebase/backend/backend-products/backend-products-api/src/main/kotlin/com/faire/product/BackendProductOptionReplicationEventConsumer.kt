// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.core.event.BatchEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

/**
 * Consumes product option events.
 *
 * Used as a marker interface for usage outside of `:backend-products`.
 */
@TagProductArea(ProductArea.PRODUCTS_API)
interface BackendProductOptionReplicationEventConsumer : BatchEventConsumer<ProductOptionEvent>
