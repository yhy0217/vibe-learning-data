package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.enrichment.products.QuickAddProduct
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class QuickAddProductProducer @Inject internal constructor(
    private val quickAddProductsFetcher: LayoutQuickAddProductAdapter,
) : Producer {
    @Produces
    fun produces(products: List<LayoutProduct>): List<QuickAddProduct> {
        val productsByToken = products.associateBy { it.token!!.toToken<PRODUCT>() }
        return quickAddProductsFetcher.convertProducts(
            products = products,
        ).map { (productToken, quickAddProduct) ->
            SoldOutQuickAddOptionResolver.withSoldOutOptionFallback(
                quickAddProduct = quickAddProduct,
                product = productsByToken.getValue(productToken),
            )
        }
    }
}
