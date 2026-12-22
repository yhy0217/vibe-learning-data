package com.faire.reorder_hub.producers.product_tiles

import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Should include market badge on reorder hub
 */
@Singleton
internal class IncludeMarketBadgeProducer @Inject constructor() : Producer {
    @Produces
    fun produces(): Boolean = true
}
