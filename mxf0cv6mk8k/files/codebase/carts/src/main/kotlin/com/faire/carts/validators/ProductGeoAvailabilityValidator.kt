package com.faire.carts.validators

import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.product_restrictions.ProductGeoRestrictionRules
import com.faire.proto.data.CartItemIssue
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * This validator checks if products in the cart are available in the retailer's
 * country or state based on product-specific geo restrictions set by brands.
 */
@Singleton
internal class ProductGeoAvailabilityValidator @Inject constructor(
    private val cartItemIssueBuilder: CartItemIssueBuilder,
    private val productRestrictionRules: ProductGeoRestrictionRules,
) : CartItemsBulkValidator {
    override fun validateAndCreateIssues(
        cartItemsToValidate: Collection<CartItemForValidation>,
        cartItemSuperset: Set<CartItemForValidation>,
        retailer: CartRetailer,
    ): Map<Token<CART_ITEM>, CartItemIssue> {
        val productToBrandMap = cartItemsToValidate.associate { it.product.token to it.brandToken }
        val productGeoRestrictionData = productRestrictionRules.getProductGeoRestrictionDataForRetailer(
            retailerToken = retailer.token,
            productToBrandMap = productToBrandMap,
        )

        val removedItems = cartItemsToValidate
            .filter { cartItem -> productGeoRestrictionData.contains(cartItem.product.token) }
            .associate { it.token to cartItemIssueBuilder.productGeoRestrictedItem() }

        return removedItems
    }
}
