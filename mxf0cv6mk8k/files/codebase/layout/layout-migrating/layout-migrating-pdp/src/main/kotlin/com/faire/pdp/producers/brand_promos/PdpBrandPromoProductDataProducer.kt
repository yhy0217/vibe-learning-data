package com.faire.pdp.producers.brand_promos

import com.faire.brand.promos.ProductData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Feeds the product being viewed into the shared brand-promo producer chain, which resolves the
 * product promos the retailer qualifies for and builds a `BrandProductPromoPriceCalculator` from
 * them.
 *
 * A set of one: the chain is shared with the tile and cart graphs, which enrich many products at a
 * time, while a product page has exactly one.
 */
@Singleton
class PdpBrandPromoProductDataProducer @Inject constructor() : Producer {
    @Produces
    fun produces(product: Product): Set<ProductData> = setOf(ProductData.fromProduct(product))
}
