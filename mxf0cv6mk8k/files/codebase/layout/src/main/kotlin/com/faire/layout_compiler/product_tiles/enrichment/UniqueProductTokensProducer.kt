package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.ProductForEnrichment
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
internal class UniqueProductTokensProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        pageProducts: List<ProductForEnrichment>,
    ): Set<Token<PRODUCT>> = pageProducts.mapTo(LinkedHashSet()) { it.token }
}
