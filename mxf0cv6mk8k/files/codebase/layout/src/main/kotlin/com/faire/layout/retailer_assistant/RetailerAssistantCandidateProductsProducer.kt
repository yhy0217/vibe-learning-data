package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.layout.retailer_assistant.RetailerAssistantActiveBrandsProducer.ActiveBrands
import com.faire.layout_compiler.product_tiles.producers.EnhancedProductsProducer.InitialProducts
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The requested products that can be returned before per-product state is read: published products of active brands.
 */
@Singleton
@RunOnRequestThread
internal class RetailerAssistantCandidateProductsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        @InitialProducts products: List<LayoutProduct>,
        @ActiveBrands activeBrandsByToken: Map<Token<BRAND>, LayoutBrand>,
    ): Map<Token<PRODUCT>, LayoutProduct> {
        return products
            .filter { product ->
                product.lifecycleState == Product.LifecycleState.PUBLISHED &&
                    product.brandToken?.toToken<BRAND>() in activeBrandsByToken
            }
            .associateBy { it.token!!.toToken<PRODUCT>() }
    }
}
