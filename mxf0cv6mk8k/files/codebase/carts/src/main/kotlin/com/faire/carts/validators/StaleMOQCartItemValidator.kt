package com.faire.carts.validators

import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.proto.data.CartItemIssue
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class StaleMOQCartItemValidator @Inject constructor(
    private val cartItemIssueBuilder: CartItemIssueBuilder,
) : CartItemsBulkValidator {
    override fun validateAndCreateIssues(
        cartItemsToValidate: Collection<CartItemForValidation>,
        cartItemSuperset: Set<CartItemForValidation>,
        retailer: CartRetailer,
    ): Map<Token<CART_ITEM>, CartItemIssue> {
        return cartItemsToValidate.filter { it.isMinOrderQuantityMismatch() }
            .associate { it.token to createIssue(it) }
    }

    private fun createIssue(cartItem: CartItemForValidation): CartItemIssue {
        return cartItemIssueBuilder.invalidMOQ(cartItem.applicableMinOrderQuantity())
    }

    private fun CartItemForValidation.isMinOrderQuantityMismatch(): Boolean {
        return when {
            // Don't apply min order quantity checks for open sizing products, they have their own CartItemValidator
            product.isOpenSizing -> false

            // If items are part of a prepack, minimum order quantity validation does not apply
            isPartOfCollection -> false

            // If the item has zero quantity it's been removed, so keep allow it.
            else -> quantity > 0 && quantity < applicableMinOrderQuantity()
        }
    }

    private fun CartItemForValidation.applicableMinOrderQuantity(): Long {
        return appliedCustomizations.maxOfOrNull { it.minOrderQuantity } ?: product.minOrderQuantity
    }
}
