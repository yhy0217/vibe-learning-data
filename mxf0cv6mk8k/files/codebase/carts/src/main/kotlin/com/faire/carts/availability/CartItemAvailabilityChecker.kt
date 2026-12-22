package com.faire.carts.availability

import com.faire.carts.availability.CartItemAvailabilityRules.UnavailableReason
import com.faire.carts.v2.CartProductForCartRetrieval
import com.faire.carts.v2.CartProductOptionForCartRetrieval
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.product.prepacks.PrepackSellabilityResolver
import com.faire.proto.data.Product

internal object CartItemAvailabilityChecker {

    fun getPrepackUnavailableReason(input: PrepackAvailabilityData): UnavailableReason? {
        if (input.merchandisingType == Product.MerchandisingType.DISPLAY) return null
        if (input.isSalesPaused || input.prepack.items.any { it.isSalesPaused }) return UnavailableReason.OUT_OF_STOCK
        val isSellable = PrepackSellabilityResolver.isSellable(
            items = input.prepack.items.map { item ->
                PrepackSellabilityResolver.Item(
                    availableUnits = item.availableUnits.asNullableLong,
                    quantityPerPack = item.quantityPerPack,
                )
            },
            allowSalesWhenOutOfStock = input.allowSalesWhenOutOfStock,
        )
        return if (isSellable) null else UnavailableReason.OUT_OF_STOCK
    }

    fun detectUnavailableReasons(
        items: List<CartItemForAvailabilityCheck>,
        cartProductsByProductToken: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        cartProductOptionsByProductOptionToken: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
        prepacksByToken: Map<Token<PREPACK>, PrepackForAvailabilityCheck>,
    ): Map<Token<CART_ITEM>, UnavailableReason> {
        return items
            .asSequence()
            .mapNotNull { item ->
                val reason = if (item.prepackToken != null) {
                    detectPrepackUnavailableReason(item, cartProductsByProductToken, prepacksByToken)
                } else {
                    detectSingleItemUnavailableReason(
                        item = item,
                        cartProductsByProductToken = cartProductsByProductToken,
                        cartProductOptionsByProductOptionToken = cartProductOptionsByProductOptionToken,
                    )
                } ?: return@mapNotNull null
                item.cartItemToken to reason
            }
            .toMap()
    }

    private fun detectSingleItemUnavailableReason(
        item: CartItemForAvailabilityCheck,
        cartProductsByProductToken: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        cartProductOptionsByProductOptionToken: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartRetrieval>,
    ): UnavailableReason? {
        val product = cartProductsByProductToken.getValue(item.productToken)
        val productOption = cartProductOptionsByProductOptionToken.getValue(item.productOptionToken)

        return CartItemAvailabilityRules.getUnavailableReason(
            CartItemAvailabilityRules.CartItemAvailabilityData(
                isDeleted = productOption.isDeleted,
                allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock == true,
                availableUnits = productOption.availableUnits,
                isSalesPaused = product.isSalesPaused || productOption.isSalesPaused,
                merchandisingType = product.merchandisingType,
            ),
        )
    }

    private fun detectPrepackUnavailableReason(
        item: CartItemForAvailabilityCheck,
        cartProductsByProductToken: Map<Token<PRODUCT>, CartProductForCartRetrieval>,
        prepacksByToken: Map<Token<PREPACK>, PrepackForAvailabilityCheck>,
    ): UnavailableReason? {
        val product = cartProductsByProductToken[item.productToken] ?: return null
        val prepack = prepacksByToken[item.prepackToken] ?: return null

        return getPrepackUnavailableReason(
            PrepackAvailabilityData(
                prepack = prepack,
                allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock == true,
                isSalesPaused = product.isSalesPaused,
                merchandisingType = product.merchandisingType,
            ),
        )
    }

    internal data class PrepackAvailabilityData(
        val prepack: PrepackForAvailabilityCheck,
        val allowSalesWhenOutOfStock: Boolean,
        val isSalesPaused: Boolean,
        val merchandisingType: Product.MerchandisingType?,
    )
}
