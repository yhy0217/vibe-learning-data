package com.faire.reorder_hub.producers.product_tiles

import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Reorder hub products are not already enhanced
 */
@Singleton
internal class ProductsAlreadyEnhancedProducer @Inject constructor() : Producer {
    @Produces
    fun produces(): Boolean = false
}
