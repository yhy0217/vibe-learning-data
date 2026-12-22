package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireCache
import com.faire.layout.persistence.DbBrand.Companion.getBrandsByTokens
import com.faire.layout_compiler.product_tiles.ProvidedLayoutEntities
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LayoutBrandProducer @Inject internal constructor(
    private val wireCache: WireCache,
) : Producer {

    @Produces
    fun produces(
        brandTokens: Set<Token<BRAND>>,
        providedLayoutEntities: ProvidedLayoutEntities?,
    ): List<LayoutBrand> {
        if (providedLayoutEntities != null) {
            return providedLayoutEntities.brands
        }

        return wireCache.getBrandsByTokens(brandTokens).values.toList()
    }
}
