package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.layout_compiler.brand_tiles.producers.BrandTokenForBrandTileProducer.BrandTokensForBrandTiles
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
class RecommenderDataLoadedBrandTokensProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        productTokens: List<Token<PRODUCT>>,
        productAndBrandPairByToken: Map<Token<PRODUCT>, Pair<LayoutProduct, LayoutBrand>>,
        @BrandTokensForBrandTiles brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        return productTokens.mapNotNullToSet { token ->
            productAndBrandPairByToken[token]?.second?.token?.toToken<BRAND>()
        } + brandTokens
    }
}
