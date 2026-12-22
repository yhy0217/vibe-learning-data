package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.layout.inventory.LayoutProductOptionAvailableInventoryFetcher
import com.faire.layout.purchasableOptions
import com.faire.layout_compiler.product_tiles.producers.EnhancedProductsProducer.InitialProducts
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher.InventoryInformation
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

@Singleton
internal class LayoutQuickAddOptionAvailableInventoryProducer @Inject constructor(
    private val productOptionAvailableInventoryFetcher: LayoutProductOptionAvailableInventoryFetcher,
) : Producer {
    @Produces
    fun produces(
        @InitialProducts products: List<LayoutProduct>,
    ): Map<Token<TokenType.PRODUCT_OPTION>, InventoryInformation> {
        val productTokens = products.asSequence()
            .filter { it.purchasableOptions().size == 1 }
            .mapToSet { it.token!!.toToken<TokenType.PRODUCT>() }
        return productOptionAvailableInventoryFetcher.getProductOptionInventoryInfo(productTokens)
    }

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    @Target(AnnotationTarget.VALUE_PARAMETER)
    annotation class ForQuickAdd
}
