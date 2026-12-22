package com.faire.reorder_hub.producers.product_tiles

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductTokensByRenderingConfigProducer @Inject constructor() : Producer {
    @Produces
    fun produce(productTokens: List<Token<PRODUCT>>): Map<LegacyRenderingConfig, List<Token<PRODUCT>>> {
        return mapOf(LegacyRenderingConfig.DISCOVER_PREVIOUS_ORDERED_FOCUS to productTokens)
    }
}
