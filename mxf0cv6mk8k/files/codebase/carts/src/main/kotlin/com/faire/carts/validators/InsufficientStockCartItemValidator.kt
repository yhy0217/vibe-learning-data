package com.faire.carts.validators

import com.faire.carts.CartSetting.ENABLE_PREPACK_PACK_LEVEL_STOCK_ISSUE_261014
import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.proto.data.CartItemIssue
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class InsufficientStockCartItemValidator @Inject internal constructor(
    private val cartItemIssueBuilder: CartItemIssueBuilder,
    private val settings: Settings,
) : CartItemValidator {
    override fun match(cartItem: CartItemForValidation, retailer: RetailerForValidation?): Boolean {
        return hasInsufficientStock(cartItem)
    }

    override fun createIssue(cartItem: CartItemForValidation, retailer: RetailerForValidation?): CartItemIssue {
        return cartItemIssueBuilder.insufficientStock(getAvailableUnits(cartItem))
    }

    private fun hasInsufficientStock(cartItem: CartItemForValidation): Boolean {
        return when {
            cartItem.isPrePack && settings.get(cartItem.brandToken, ENABLE_PREPACK_PACK_LEVEL_STOCK_ISSUE_261014) -> false
            cartItem.product.allowSalesWhenOutOfStock -> false
            // OutOfStock has its own CartItemValidator
            cartItem.product.isSalesPaused -> false
            cartItem.productOption.isSalesPaused -> false
            // If the item doesn't keep track of available units, it can likely be allowed
            cartItem.productOption.availableUnits == null -> false
            // Non-prepack zero-stock is OutOfStock's territory (so live OOS owns it); prepacks
            // keep their existing zero-stock handling via the prepack quantity-reduction resolver.
            !cartItem.isPrePack && cartItem.productOption.availableUnits!! <= 0L -> false
            else -> cartItem.quantity > cartItem.productOption.availableUnits!!
        }
    }

    private fun getAvailableUnits(cartItem: CartItemForValidation): Long {
        val availableUnits = cartItem.productOption.availableUnits?.coerceAtLeast(0) ?: return 0

        val unitMultiplier = cartItem.product.unitMultiplier
        if (unitMultiplier == 0L) return availableUnits

        return availableUnits - (availableUnits % unitMultiplier)
    }
}
