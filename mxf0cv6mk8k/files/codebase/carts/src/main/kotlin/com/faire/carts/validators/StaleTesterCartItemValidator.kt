package com.faire.carts.validators

import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.proto.data.CartItemIssue
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class StaleTesterCartItemValidator @Inject internal constructor(
    private val cartItemIssueBuilder: CartItemIssueBuilder,
) : CartItemValidator {
    override fun match(cartItem: CartItemForValidation, retailer: RetailerForValidation?): Boolean {
        return cartItem.hasStaleTester()
    }

    override fun createIssue(cartItem: CartItemForValidation, retailer: RetailerForValidation?): CartItemIssue {
        return cartItemIssueBuilder.staleTesterPresent()
    }

    private fun CartItemForValidation.hasStaleTester(): Boolean {
        return includesTester && !productOption.hasTesters
    }
}
