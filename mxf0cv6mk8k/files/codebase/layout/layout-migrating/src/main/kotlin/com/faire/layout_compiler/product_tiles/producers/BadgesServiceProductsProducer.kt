package com.faire.layout_compiler.product_tiles.producers

import com.faire.badges.BadgesService
import com.faire.badges.toBadgeServiceProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.layout_compiler.product_tiles.producers.EnhancedProductsProducer.InitialProducts
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
class BadgesServiceProductsProducer @Inject constructor() : Producer {
    @Produces
    fun produce(
        @InitialProducts initialProducts: List<LayoutProduct>,
        productsByRenderingConfig: Map<LegacyRenderingConfig, List<Token<PRODUCT>>>,
    ): Map<LegacyRenderingConfig, List<BadgesService.Product>> {
        val productsByToken = initialProducts.associateBy { it.token!!.toToken<PRODUCT>() }
        return productsByRenderingConfig.mapValues { (_, productTokens) ->
            productTokens.mapNotNull { productsByToken[it]?.toBadgeServiceProduct() }
        }
    }
}
