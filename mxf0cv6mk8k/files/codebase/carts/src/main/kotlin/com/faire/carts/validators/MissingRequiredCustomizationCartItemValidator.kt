package com.faire.carts.validators

import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.toToken
import com.faire.proto.data.CartItemIssue
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class MissingRequiredCustomizationCartItemValidator @Inject internal constructor(
    private val cartItemIssueBuilder: CartItemIssueBuilder,
) : CartItemValidator {
    override fun match(cartItem: CartItemForValidation, retailer: RetailerForValidation?): Boolean {
        return cartItem.isRequiredCustomizationMismatch()
    }

    override fun createIssue(cartItem: CartItemForValidation, retailer: RetailerForValidation?): CartItemIssue {
        return cartItemIssueBuilder.missingCustomization()
    }

    private fun CartItemForValidation.isRequiredCustomizationMismatch(): Boolean {
        return !customizations.map { it.productCustomizationToken!!.toToken<PRODUCT_CUSTOMIZATION>() }
            .containsAll(product.requiredCustomizationTokens)
    }
}
