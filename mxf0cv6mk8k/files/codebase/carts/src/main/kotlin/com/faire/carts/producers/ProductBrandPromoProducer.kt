package com.faire.carts.producers

import com.faire.brand.promos.ProductBrandPromoFetcher
import com.faire.brand.promos.ProductBrandPromoResults
import com.faire.brand.promos.ProductData
import com.faire.carts.v2.CartRetailer
import com.faire.enrichment.products.ProductEnrichmentBatchSizes.PRODUCT_PROMO_PRICES_PRODUCER_BATCH_SIZE
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductBrandPromoProducer @Inject internal constructor(
    private val productBrandPromoFetcher: ProductBrandPromoFetcher,
) : Producer {
    @Produces
    fun produce(
        @Batched(PRODUCT_PROMO_PRICES_PRODUCER_BATCH_SIZE) products: Set<ProductData>,
        cartRetailer: CartRetailer,
    ): List<ProductBrandPromoResults> {
        val retailerToken = cartRetailer.token
        return listOf(productBrandPromoFetcher.fetchPromosForProducts(products, retailerToken))
    }
}
