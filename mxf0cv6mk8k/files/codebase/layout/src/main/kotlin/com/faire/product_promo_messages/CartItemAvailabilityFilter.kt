package com.faire.product_promo_messages

import com.faire.carts.availability.CartItemAvailabilityRules
import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapNotNullToSet
import com.faire.core.protos.ProductAvailabilityStatusCalculator
import com.faire.layout.persistence.CartItemPromoDetail
import com.faire.layout.persistence.CartPromoPrepackItem
import com.faire.product.prepacks.PrepackSellabilityResolver
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product

internal object CartItemAvailabilityFilter {
    fun availableItems(
        cartItems: List<CartItemPromoDetail>,
        productsByToken: Map<Token<PRODUCT>, LayoutProduct>,
        availableUnitsByOptionToken: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
        prepackItemsByToken: Map<Token<PREPACK>, List<CartPromoPrepackItem>> = mapOf(),
    ): List<CartItemPromoDetail> {
        val unavailablePrepacks = cartItems.asSequence()
            .distinctBy { it.prepackToken }
            .mapNotNullToSet { cartItem ->
                val prepackToken = cartItem.prepackToken ?: return@mapNotNullToSet null
                if (cartItem.merchandisingType == Product.MerchandisingType.DISPLAY) return@mapNotNullToSet null
                val prepackItems = prepackItemsByToken[prepackToken] ?: return@mapNotNullToSet null
                val product = productsByToken[cartItem.productToken] ?: return@mapNotNullToSet null
                prepackToken.takeIf { isPrepackUnavailable(product, prepackItems, availableUnitsByOptionToken) }
            }
        return cartItems.filterNot { cartItem ->
            val prepackToken = cartItem.prepackToken
            if (prepackToken != null) {
                return@filterNot prepackToken in unavailablePrepacks
            }
            val product = productsByToken[cartItem.productToken] ?: return@filterNot false
            val option = product.options.firstOrNull { it.token == cartItem.productOptionToken.id }
            val reason = CartItemAvailabilityRules.getUnavailableReason(
                CartItemAvailabilityRules.CartItemAvailabilityData(
                    isDeleted = option?.lifecycleState == Product.LifecycleState.SOFT_DELETED,
                    allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock == true,
                    availableUnits = availableUnitsByOptionToken[cartItem.productOptionToken]
                        ?: InventoryQuantity.Untracked,
                    isSalesPaused = isSalesPaused(product) ||
                        ProductAvailabilityStatusCalculator.isOutOfStock(option?.state),
                    merchandisingType = cartItem.merchandisingType,
                ),
            )
            reason == CartItemAvailabilityRules.UnavailableReason.OUT_OF_STOCK
        }
    }

    private fun isPrepackUnavailable(
        product: LayoutProduct,
        prepackItems: List<CartPromoPrepackItem>,
        availableUnitsByOptionToken: Map<Token<PRODUCT_OPTION>, InventoryQuantity>,
    ): Boolean {
        return isSalesPaused(product) ||
            prepackItems.any { ProductAvailabilityStatusCalculator.isOutOfStock(it.saleState) } ||
            !PrepackSellabilityResolver.isSellable(
                items = prepackItems.map { item ->
                    PrepackSellabilityResolver.Item(
                        availableUnits = if (item.saleState == null) {
                            0L
                        } else {
                            availableUnitsByOptionToken[item.productOptionToken]?.getQuantityOrNull()
                        },
                        quantityPerPack = item.quantityPerPack,
                    )
                },
                allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock == true,
            )
    }

    private fun isSalesPaused(product: LayoutProduct): Boolean {
        return product.lifecycleState == Product.LifecycleState.PUBLISHED &&
            product.state == Product.State.SALES_PAUSED
    }
}
