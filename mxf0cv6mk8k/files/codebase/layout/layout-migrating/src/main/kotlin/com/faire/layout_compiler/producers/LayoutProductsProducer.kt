package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
class LayoutProductsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        productTokens: List<Token<PRODUCT>>,
        productAndBrandPairByToken: Map<Token<PRODUCT>, Pair<LayoutProduct, LayoutBrand>>,
    ): List<LayoutProduct> {
        return productTokens.mapNotNull { token ->
            productAndBrandPairByToken[token]?.first
        }
    }
}
