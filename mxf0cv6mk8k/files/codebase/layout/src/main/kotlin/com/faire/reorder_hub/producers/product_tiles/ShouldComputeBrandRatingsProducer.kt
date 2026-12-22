package com.faire.reorder_hub.producers.product_tiles

import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Should compute brand ratings in the reorder hub
 */
@Singleton
internal class ShouldComputeBrandRatingsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(): Boolean = true
}
