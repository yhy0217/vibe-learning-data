package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.layout_compiler.product_tiles.producers.EnhancedProductsProducer.InitialProducts
import com.faire.layout_compiler.product_tiles.producers.EnhancedProductsProducer.ProductsAlreadyEnhanced
import com.faire.layout_compiler.product_tiles.producers.LayoutPrepackOptionAvailableInventoryProducer.ForPrePack
import com.faire.prepack.PrePackUtils
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher.InventoryInformation
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
class LayoutEnhancedProductsProducer @Inject internal constructor(
    private val prePackUtils: PrePackUtils,
) : Producer {
    @Produces
    fun produce(
        @InitialProducts initialProducts: List<LayoutProduct>,
        @ProductsAlreadyEnhanced productsAlreadyEnhanced: Boolean,
        prePackData: List<PrePackUtils.DataLoader.PrepackData>,
        @ForPrePack productOptionsAvailableInventory: Map<Token<PRODUCT_OPTION>, InventoryInformation>,
    ): List<LayoutProduct> {
        if (initialProducts.isEmpty()) return listOf()
        if (productsAlreadyEnhanced) return initialProducts

        val productTokens = initialProducts.mapToSet { it.token!!.toToken<TokenType.PRODUCT>() }
        val filteredPrePackData = prePackData.filter { prePack ->
            productTokens.contains(prePack.itemProductToken)
        }

        return enhanceProducts(initialProducts, filteredPrePackData, productOptionsAvailableInventory)
    }

    private fun enhanceProducts(
        unenhancedProducts: List<LayoutProduct>,
        prePackData: List<PrePackUtils.DataLoader.PrepackData>,
        productOptionsAvailableInventory: Map<Token<PRODUCT_OPTION>, InventoryInformation>,
    ): List<LayoutProduct> {
        val prePackUtilProducts = unenhancedProducts.map { it.toPrePackUtilsProduct() }
        val enhancedPrePackUtilsProductsByProductToken = prePackUtils.getPrePackEnhancementsByProduct(
            products = prePackUtilProducts,
            prePackData = prePackData,
            inventoryQuantities = productOptionsAvailableInventory.mapValues { it.value.availableQuantity },
        ).associateBy { it.productToken }

        return unenhancedProducts.mapNotNull { product ->
            val productToken = product.token!!.toToken<TokenType.PRODUCT>()
            val enhancedProduct = enhancedPrePackUtilsProductsByProductToken[productToken] ?: return@mapNotNull null
            product.copy(
                hasPrePacksAvailable = enhancedProduct.hasPrePacksAvailable == true,
                options = enhancedProduct.options.map { it.toLayoutProductOption() },
            )
        }
    }
}
