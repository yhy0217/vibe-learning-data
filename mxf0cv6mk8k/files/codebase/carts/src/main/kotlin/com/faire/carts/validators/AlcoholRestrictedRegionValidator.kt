package com.faire.carts.validators

import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.proto.data.CartItemIssue
import com.faire.restricted_products.AlcoholProductUtils
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class AlcoholRestrictedRegionValidator @Inject internal constructor(
    private val cartItemIssueBuilder: CartItemIssueBuilder,
    private val alcoholProductUtils: AlcoholProductUtils,
) : CartItemValidator {

    override fun match(cartItem: CartItemForValidation, retailer: RetailerForValidation?): Boolean {
        if (cartItem.quantity <= 0 || retailer == null) {
            return false
        }

        return alcoholProductUtils.isProductRestrictedForSessionCart(
            retailerCountry = retailer.country,
            product = AlcoholProductUtils.AlcoholProductUtilsProduct(
                productToken = cartItem.product.token,
                taxonomyTypeToken = cartItem.product.taxonomyTypeToken,
            ),
        )
    }

    override fun createIssue(cartItem: CartItemForValidation, retailer: RetailerForValidation?): CartItemIssue {
        return cartItemIssueBuilder.alcoholRestrictedRegion()
    }
}
