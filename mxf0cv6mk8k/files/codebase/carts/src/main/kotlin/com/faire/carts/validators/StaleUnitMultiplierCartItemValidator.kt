package com.faire.carts.validators

import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.proto.data.CartItemIssue
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.math.ceil

/**
 * Note: Unit multipliers are sometimes referred to as "case size".
 */
@Singleton
internal class StaleUnitMultiplierCartItemValidator @Inject internal constructor(
    private val cartItemIssueBuilder: CartItemIssueBuilder,
) : CartItemsBulkValidator {
    override fun validateAndCreateIssues(
        cartItemsToValidate: Collection<CartItemForValidation>,
        cartItemSuperset: Set<CartItemForValidation>,
        retailer: CartRetailer,
    ): Map<Token<CART_ITEM>, CartItemIssue> {
        return cartItemsToValidate.filter { it.isUnitMultiplierMismatch() }
            .associate { it.token to createIssue(it) }
    }

    private fun createIssue(cartItem: CartItemForValidation): CartItemIssue {
        val currentUnitMultiplier = cartItem.product.unitMultiplier
        val currentQuantity = cartItem.quantity

        // suggested quantity when UnitMultiplier (and MOQ) change(s) for an item
        val suggestedQuantity = maxOf(
            ceil(currentQuantity / currentUnitMultiplier.toDouble()).toLong() * currentUnitMultiplier,
            cartItem.applicableMinOrderQuantity(),
        )

        return cartItemIssueBuilder.invalidUnitMultiplier(cartItem.product.unitMultiplier, suggestedQuantity)
    }

    private fun CartItemForValidation.isUnitMultiplierMismatch(): Boolean {
        return when {
            // If items are part of a prepack, we validate quantities elsewhere (CartUpdatePrepackRatiosProducer)
            isPartOfCollection -> false
            // Product is not for sale, so DeactivatedItemCartItemValidator will address it
            !product.isForSale -> false
            else -> quantity % product.unitMultiplier != 0L
        }
    }

    private fun CartItemForValidation.applicableMinOrderQuantity(): Long {
        return appliedCustomizations.maxOfOrNull { it.minOrderQuantity } ?: product.minOrderQuantity
    }
}
