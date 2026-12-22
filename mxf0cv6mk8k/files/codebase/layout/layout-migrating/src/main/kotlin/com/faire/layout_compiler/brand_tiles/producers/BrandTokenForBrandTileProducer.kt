package com.faire.layout_compiler.brand_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

/**
 * Produces brand tokens for brand tiles.
 */
@Singleton
@RunOnRequestThread
class BrandTokenForBrandTileProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @BrandTokensForBrandTiles brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        // This producer just produces brand token to re-use some existing producers in product tiles producers
        return brandTokens
    }

    @Qualifier
    @Target(AnnotationTarget.VALUE_PARAMETER)
    @Retention(AnnotationRetention.RUNTIME)
    annotation class BrandTokensForBrandTiles
}
