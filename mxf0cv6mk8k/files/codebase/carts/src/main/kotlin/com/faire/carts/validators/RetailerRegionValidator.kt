package com.faire.carts.validators

import com.faire.brand.restrictions.BrandRestrictionRules
import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.proto.data.CartItemIssue
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerRegionValidator @Inject constructor(
    cartItemIssueBuilder: CartItemIssueBuilder,
    brandRestrictionRules: BrandRestrictionRules,
) : CartItemsBulkValidator, BaseRetailerRegionValidator(cartItemIssueBuilder, brandRestrictionRules) {
    override fun validateAndCreateIssues(
        cartItemsToValidate: Collection<CartItemForValidation>,
        cartItemSuperset: Set<CartItemForValidation>,
        retailer: CartRetailer,
    ): Map<Token<CART_ITEM>, CartItemIssue> {
        return getCartItemsWithIssue(cartItemsToValidate.groupBy { it.brandToken }, retailer)
            .map { it.first.token to it.second }
            .toMap()
    }
}
