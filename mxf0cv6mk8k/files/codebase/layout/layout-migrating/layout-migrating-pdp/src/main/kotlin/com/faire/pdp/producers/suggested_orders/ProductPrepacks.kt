package com.faire.pdp.producers.suggested_orders

import com.faire.proto.data.ProductCollection

/**
 * The product's published prepacks, as the shared [SuggestedOrdersProductViewProducer] needs them.
 *
 * Loading them is the runtime-specific part — the monolith queries its own tables, the Layout
 * service reassembles them from its replica — so each graph emits this from its own prepack
 * producer and the mapping over it stays shared.
 */
data class ProductPrepacks(
    val publishedPrepacks: List<ProductCollection>,
)
