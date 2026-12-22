package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
class LoadedBrandsInLayoutProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        brandTokens: Set<Token<BRAND>>,
        productAndBrandPairByToken: Map<Token<PRODUCT>, Pair<LayoutProduct, LayoutBrand>>,
        brandsByToken: Map<Token<BRAND>, LayoutBrand>,
    ): List<LayoutBrand> {
        val allBrandsByToken = brandsByToken + productAndBrandPairByToken.values
            .associate { it.second.token!!.toToken<BRAND>() to it.second }

        return brandTokens.mapNotNull { allBrandsByToken[it] }
    }
}
