package com.faire.carts.producers

import com.faire.carts.metrics.ProductLeadTimeCartLoadMetric
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductLeadTimeLoader
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product.LeadTimeBounds
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Batch-loads replicated product-level lead time overrides for the products in the cart.
 */
@Singleton
@TagProductArea(ProductArea.CART)
internal class CartProductLeadTimeOverridesProducer @Inject internal constructor(
    private val cartProductLeadTimeLoader: CartProductLeadTimeLoader,
) : Producer {
    @Produces
    fun produces(
        cartProducts: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
    ): Map<Token<PRODUCT>, LeadTimeBounds> {
        val overrides = cartProductLeadTimeLoader.loadProductLeadTimeOverrides(cartProducts.keys)

        ProductLeadTimeCartLoadMetric.increment(
            ProductLeadTimeCartLoadMetric.Labels.HAS_ANY_PRODUCT_LEVEL_LEAD_TIME withValue overrides.isNotEmpty(),
        )

        return overrides
    }
}
