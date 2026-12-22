package com.faire.carts.validators

import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.proto.data.CartItemIssue
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class OutOfStockCartItemValidator @Inject internal constructor(
    private val cartItemIssueBuilder: CartItemIssueBuilder,
) : CartItemValidator {
    override fun match(cartItem: CartItemForValidation, retailer: RetailerForValidation?): Boolean {
        if (cartItem.product.isSalesPaused || cartItem.productOption.isSalesPaused) return true
        if (cartItem.product.allowSalesWhenOutOfStock) return false
        if (cartItem.isPrePack) return false
        val availableUnits = cartItem.productOption.availableUnits ?: return false
        return availableUnits <= 0L
    }

    override fun createIssue(cartItem: CartItemForValidation, retailer: RetailerForValidation?): CartItemIssue {
        return cartItemIssueBuilder.productOutOfStock()
    }
}
