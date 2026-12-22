package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout_compiler.brand_tiles.producers.BrandTokenForBrandTileProducer.BrandTokensForBrandTiles
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val BATCHED_BRAND_TOKENS_COUNT = 30

@Singleton
class WireBrandsProducer @Inject internal constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
) : Producer {
    @Produces
    fun produces(
        @Batched(BATCHED_BRAND_TOKENS_COUNT)
        @BrandTokensForBrandTiles brandsTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, LayoutBrand> {
        return layoutEntitiesProvider.getLayoutBrandsByToken(brandsTokens)
    }
}
