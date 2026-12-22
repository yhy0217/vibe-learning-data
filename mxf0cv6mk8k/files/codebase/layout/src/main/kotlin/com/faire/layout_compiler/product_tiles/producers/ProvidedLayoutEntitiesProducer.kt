package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.layout.ProductForEnrichment
import com.faire.layout_compiler.product_tiles.ProvidedLayoutEntities
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@Singleton
class ProvidedLayoutEntitiesProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        products: List<ProductForEnrichment>,
        productAndBrandPairByToken: Map<Token<PRODUCT>, Pair<LayoutProduct, LayoutBrand>>,
        brandsByToken: Map<Token<BRAND>, LayoutBrand>,
    ): ProvidedLayoutEntities? {
        val survivingProductTokens = products.mapToSet { it.token }
        val allBrands = brandsByToken.values + productAndBrandPairByToken.values
            .map { it.second }

        return ProvidedLayoutEntities(
            products = survivingProductTokens.mapNotNull { token ->
                productAndBrandPairByToken[token]?.first
            },
            brands = allBrands,
        )
    }
}
