package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.enrichment.products.QuickAddProduct
import com.faire.layout.purchasableOptions
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.products.inventory.mapToInventoryKeys
import com.faire.proto.data.LayoutProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class LayoutQuickAddProductAdapter @Inject internal constructor(
    private val productOptionAvailableInventoryFetcher: ProductOptionAvailableInventoryFetcher,
) {
    fun fromProduct(product: LayoutProduct): QuickAddProduct {
        val purchasableOptions = product.purchasableOptions()
        val onlyOptionOrNull = purchasableOptions.singleOrNull()
        val isPrepack = onlyOptionOrNull?.token.isValidTokenOf(TokenType.PREPACK)

        return QuickAddProduct(
            productToken = product.token!!.toToken(),
            state = product.state!!,
            lifecycleState = product.lifecycleState!!,
            unitMultiplier = product.unitMultiplier!!,
            minOrderQuantity = product.minOrderQuantity!!,
            perStyleMinOrderQuantity = product.perStyleMinOrderQuantity!!,
            allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock == true,
            hasActiveCustomizations = product.hasActiveCustomizations == true,
            hasPrepacksAvailable = product.hasPrePacksAvailable == true,
            optionCount = purchasableOptions.size,
            onlyProductOptionToken = onlyOptionOrNull?.token,
            onlyProductOptionAvailableUnits = onlyOptionOrNull?.availableUnits,
            // This is the same as `unitMultiplier` unless `onlyProductOptionToken` represents a prepack
            onlyProductOptionUnitMultiplier = onlyOptionOrNull?.let { if (isPrepack) 1 else product.unitMultiplier },
            onlyProductOptionItemsPerPrepack = onlyOptionOrNull
                ?.takeIf { isPrepack }
                ?.unitCountPerCartItem
                ?.takeIf { it > 0L },
        )
    }

    fun convertProducts(
        products: Collection<LayoutProduct>,
        productOptionsAvailableInventory: Map<Token<PRODUCT_OPTION>, InventoryQuantity> = getAvailableUnits(products),
    ): Map<Token<PRODUCT>, QuickAddProduct> {
        return products.asSequence()
            .maybeAugmentProductsWithAvailableInventory(productOptionsAvailableInventory)
            .associate {
                it.token!!.toToken<PRODUCT>() to fromProduct(it)
            }
    }

    private fun getAvailableUnits(
        products: Collection<LayoutProduct>,
    ): Map<Token<PRODUCT_OPTION>, InventoryQuantity> {
        val productsWithSingleOption = products.filter { it.purchasableOptions().size == 1 }.toList()

        return productOptionAvailableInventoryFetcher.getAvailableUnits(
            productsWithSingleOption.flatMap { product ->
                product.purchasableOptions().asSequence()
                    .mapToInventoryKeys(
                        productTokenSelector = { productToken ?: product.token },
                        optionTokenSelector = { token },
                    )
            }
                .toSet(),
        ).mapKeys { it.key.optionToken }
    }
}

private fun Sequence<LayoutProduct>.maybeAugmentProductsWithAvailableInventory(
    productOptionsAvailableInventory: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
): Sequence<LayoutProduct> {
    val productsWithSingleOption = filter { it.purchasableOptions().size == 1 }.toList()
    if (productsWithSingleOption.isEmpty()) return this

    val augmentedProducts = augmentLayoutProductOptionsWithAvailableUnits(
        products = productsWithSingleOption,
        productOptionsAvailableInventory = productOptionsAvailableInventory,
    ).associateBy { it.token }

    return map { augmentedProducts[it.token] ?: it }
}

private fun augmentLayoutProductOptionsWithAvailableUnits(
    products: Collection<LayoutProduct>,
    productOptionsAvailableInventory: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
): List<LayoutProduct> {
    if (productOptionsAvailableInventory.isEmpty()) return products.toList()

    return products.map { product ->
        product.copy(
            options = product.options.map { option ->
                // If an option has a token, it may have been generated but not yet persisted. We use whatever is on the
                // ProductOption in this case.
                val newAvailableQuantity = option.token?.toToken<PRODUCT_OPTION>()?.let {
                    productOptionsAvailableInventory[it]
                }

                if (newAvailableQuantity != null) {
                    option.copy(availableUnits = newAvailableQuantity.asNullableLong)
                } else {
                    option
                }
            },
        )
    }
}
