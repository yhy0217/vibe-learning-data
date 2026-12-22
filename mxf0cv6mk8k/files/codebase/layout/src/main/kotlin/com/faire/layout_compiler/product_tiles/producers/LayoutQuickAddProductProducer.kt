package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.enrichment.products.QuickAddProduct
import com.faire.layout_compiler.product_tiles.producers.LayoutQuickAddOptionAvailableInventoryProducer.ForQuickAdd
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher.InventoryInformation
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
class LayoutQuickAddProductProducer @Inject internal constructor(
    private val quickAddProductsFetcher: LayoutQuickAddProductAdapter,
) : Producer {
    @Produces
    fun produces(
        products: List<LayoutProduct>,
        @ForQuickAdd productOptionsAvailableInventory: Map<Token<PRODUCT_OPTION>, InventoryInformation>,
    ): List<QuickAddProduct> {
        val productsByToken = products.associateBy { it.token!!.toToken<PRODUCT>() }
        return quickAddProductsFetcher.convertProducts(
            products = products,
            productOptionsAvailableInventory = productOptionsAvailableInventory.mapValues { it.value.availableQuantity },
        ).map { (productToken, quickAddProduct) ->
            SoldOutQuickAddOptionResolver.withSoldOutOptionFallback(
                quickAddProduct = quickAddProduct,
                product = productsByToken.getValue(productToken),
            )
        }
    }
}
