package com.faire.reorder_hub.producers.product_tiles

import com.faire.layout_compiler.product_tiles.ProvidedLayoutEntities
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * We do not prefetch in the reorder hub
 */
@Singleton
internal class ProvidedLayoutEntitiesProducer @Inject constructor() : Producer {
    @Produces
    fun produces(): ProvidedLayoutEntities? = null
}
