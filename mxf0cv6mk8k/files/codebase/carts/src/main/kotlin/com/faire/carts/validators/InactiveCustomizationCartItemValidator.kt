package com.faire.carts.validators

import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.proto.data.CartItemIssue
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class InactiveCustomizationCartItemValidator @Inject internal constructor(
    private val cartItemIssueBuilder: CartItemIssueBuilder,
) : CartItemValidator {
    override fun match(cartItem: CartItemForValidation, retailer: RetailerForValidation?): Boolean {
        if (cartItem.customizations.isEmpty()) return false

        val activeAppliedCustomizationTokens = cartItem.appliedCustomizations
            .filter { it.active }
            .mapToSet { it.token }

        return cartItem.customizations.any { itemCustomization ->
            val productCustomizationToken = itemCustomization.productCustomizationToken
                ?.toToken<PRODUCT_CUSTOMIZATION>()
                ?: return@any false
            productCustomizationToken !in activeAppliedCustomizationTokens
        }
    }

    override fun createIssue(cartItem: CartItemForValidation, retailer: RetailerForValidation?): CartItemIssue {
        return cartItemIssueBuilder.customizationInactive()
    }
}
