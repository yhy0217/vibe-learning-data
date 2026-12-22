package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.layout_compiler.product_tiles.ProvidedLayoutEntities
import com.faire.layout_compiler.product_tiles.producers.EnhancedProductsProducer.InitialProducts
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
class LayoutBrandTokenProducer @Inject internal constructor() : Producer {

    @Produces
    fun produces(
        @InitialProducts products: List<LayoutProduct>,
        providedLayoutEntities: ProvidedLayoutEntities?,
    ): Set<Token<BRAND>> {
        if (providedLayoutEntities != null) return providedLayoutEntities.brands.mapNotNullToSet { it.token?.toToken() }

        return products.mapToSet { it.brandToken!!.toToken<BRAND>() }
    }
}
