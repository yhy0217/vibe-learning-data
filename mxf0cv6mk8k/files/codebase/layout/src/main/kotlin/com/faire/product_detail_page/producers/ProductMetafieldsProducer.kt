package com.faire.product_detail_page.producers

import com.faire.common.toToken
import com.faire.layout.taxonomy.LayoutProductMetafieldsFetcher
import com.faire.pdp.producers.MeasurementMetafieldFilter
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.taxonomy.ProductMetafields
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The measurement filtering itself is shared with the monolith producer via [MeasurementMetafieldFilter.filterMeasurementMetafields],
 * because
 * getting it wrong is silent — an unfiltered PDP shows a free-text weight next to the structured one.
 *
 * Sharing the filter is not sufficient on its own, though: it also has to be given the same options. The monolith
 * passes `Product.options`, which is `getNonDeletedOptions()`, whereas `LayoutProduct.options` carries only the
 * *purchasable* options. Reading the wired product here would therefore miss a non-deleted but unpurchasable option
 * holding the product's only structured weight or dimension, and Layout would keep a free-text metafield the
 * monolith suppresses — which is why this reads
 * [BaseProductProducer.BaseProductData.nonDeletedOptionMeasurements] rather than `baseProductData.product.options`.
 */
@Singleton
internal class ProductMetafieldsProducer @Inject constructor(
    private val productMetafieldsFetcher: LayoutProductMetafieldsFetcher,
) : Producer {
    @Produces
    fun produces(
        baseProductData: BaseProductProducer.BaseProductData,
    ): ProductMetafields {
        val metafields = productMetafieldsFetcher.getMetafieldsForProduct(baseProductData.product.token!!.toToken())

        val filteredMetafields = MeasurementMetafieldFilter.filterMeasurementMetafields(
            metafields = metafields,
            optionMeasurements = baseProductData.nonDeletedOptionMeasurements,
        )

        return ProductMetafields(
            productMetafields = filteredMetafields,
        )
    }
}
