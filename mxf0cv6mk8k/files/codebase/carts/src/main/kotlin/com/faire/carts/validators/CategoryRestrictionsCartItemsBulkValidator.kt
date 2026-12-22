package com.faire.carts.validators

import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.proto.data.CartItemIssue
import com.faire.restricted_products.RestrictedProducts
import com.faire.retailers.restrictions.ProductForRetailerRestrictionService
import com.faire.retailers.restrictions.RetailerRestrictionService
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CategoryRestrictionsCartItemsBulkValidator @Inject constructor(
    private val cartItemIssueBuilder: CartItemIssueBuilder,
    private val retailerRestrictionService: RetailerRestrictionService,
    private val restrictedProducts: RestrictedProducts,
) : CartItemsBulkValidator {
    override fun validateAndCreateIssues(
        cartItemsToValidate: Collection<CartItemForValidation>,
        cartItemSuperset: Set<CartItemForValidation>,
        retailer: CartRetailer,
    ): Map<Token<CART_ITEM>, CartItemIssue> {
        if (!restrictedProducts.shouldApplyRestriction()) {
            return mapOf()
        }
        val positiveCartItems = cartItemsToValidate.filter { it.quantity > 0 }
        val productRestrictionStatus = retailerRestrictionService.getRetailerRestrictionForProducts(
            retailerCountry = retailer.country,
            productToShipsFromCountry = positiveCartItems.map {
                it.product.toProductForRetailerRestrictionService(it.brandToken) to it.brandShipsFromCountry
            },
            shouldLogMisses = true,
        )
        return positiveCartItems
            .filter { productRestrictionStatus[it.product.token] != null }
            .associate { it.token to cartItemIssueBuilder.categoryRestrictedRegion(it.product.taxonomyTypeName!!) }
    }
}

private fun ProductForValidation.toProductForRetailerRestrictionService(brandToken: Token<BRAND>):
    ProductForRetailerRestrictionService {
    return ProductForRetailerRestrictionService(
        token = token,
        brandToken = brandToken,
        name = name,
        taxonomyTypeToken = taxonomyTypeToken,
    )
}
