package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
class ProductTokenSetProducer @Inject constructor() : Producer {
    @Produces
    fun produces(productTokens: List<Token<PRODUCT>>): Set<Token<PRODUCT>> = productTokens.toSet()
}
