package com.faire.carts.validators

import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.proto.data.CartItemIssue
import com.faire.search.filters.products.PreorderableProductUtils
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class PreorderDisallowedCartItemValidator @Inject constructor(
    private val cartItemIssueBuilder: CartItemIssueBuilder,
    private val preorderableProductUtils: PreorderableProductUtils,
) : CartItemsBulkValidator {
    override fun validateAndCreateIssues(
        cartItemsToValidate: Collection<CartItemForValidation>,
        cartItemSuperset: Set<CartItemForValidation>,
        retailer: CartRetailer,
    ): Map<Token<CART_ITEM>, CartItemIssue> {
        val issues = mutableMapOf<Token<CART_ITEM>, CartItemIssue>()
        val cartItemsWithIssues = getCartItemsWithIssue(cartItemsToValidate, retailer.toRetailerForValidation())
        for (cartItem in cartItemsWithIssues) {
            issues[cartItem.token] = cartItemIssueBuilder.preorderDisallowed()
        }
        return issues
    }

    private fun getCartItemsWithIssue(
        cartItems: Collection<CartItemForValidation>,
        retailer: RetailerForValidation,
    ): List<CartItemForValidation> {
        val retailerCanViewPreorderableByBrand = preorderableProductUtils.currentSessionCanViewPreorderableProducts(
            preorderProductsUtilsUser = retailer.toPreorderableProductUtilsUser(),
            brandTokens = cartItems.map { it.brandToken },
        )

        return cartItems.filter {
            !retailerCanViewPreorderableByBrand.getValue(it.brandToken) && it.productOption.isPreorder
        }
    }
}

fun RetailerForValidation.toPreorderableProductUtilsUser():
    PreorderableProductUtils.PreorderableProductUtilsUser {
    return PreorderableProductUtils.PreorderableProductUtilsUser(
        isAdmin = false,
        isEmployee = false,
        isIdentityConfirmedRetailer = identityConfirmed,
        emailAddress = emailAddress,
        brandToken = null,
        retailerToken = token,
    )
}
