package com.faire.carts.validators

import com.faire.api.ApiException.Companion.badRequest
import com.faire.brand.restrictions.BrandRestrictionRules
import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.proto.data.BrandRestriction
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.CartItemWithoutProductFields
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal open class BaseRetailerRegionValidator @Inject constructor(
    private val cartItemIssueBuilder: CartItemIssueBuilder,
    private val brandRestrictionRules: BrandRestrictionRules,
) {
    fun validateAndCreateIssues(
        cartItems: List<CartItemWithoutProductFields>,
        retailer: CartRetailer?,
    ): Map<Token<CART_ITEM>, CartItemIssue> {
        return getCartItemsWithIssue(cartItems.groupBy { it.cartItem!!.brandToken?.toToken()!! }, retailer)
            .map { it.first.cartItem!!.token?.toToken<CART_ITEM>()!! to it.second }
            .toMap()
    }

    fun <T> getCartItemsWithIssue(
        brandTokenToCartItems: Map<Token<BRAND>, List<T>>,
        retailer: CartRetailer?,
    ): Sequence<Pair<T, CartItemIssue>> {
        if (retailer?.country == null) {
            return sequenceOf()
        }

        val restrictedBrands = brandRestrictionRules.getRetailerRestrictionsWithRetailer(
            brandRestrictionsRetailer = retailer.toBrandRestrictionsRetailer(),
            brandTokens = brandTokenToCartItems.keys,
        )
            // Do not create cart item issues for business use buyer restriction.
            // See https://github.com/Faire/backend/pull/240871#pullrequestreview-4052278821
            .mapValues { (_, restrictions) -> restrictions.filter { it != BrandRestriction.BUSINESS_USE_BUYER_BANNED } }
            .filter { it.value.isNotEmpty() }

        return brandTokenToCartItems
            .asSequence()
            .filter { it.key in restrictedBrands }
            .flatMap { (brandToken, cartItems) ->
                cartItems.map { Pair(it, brandRestrictionToCartIssue(restrictedBrands.getValue(brandToken).first())) }
            }
    }

    private fun brandRestrictionToCartIssue(brandRestriction: BrandRestriction): CartItemIssue {
        return when (brandRestriction) {
            BrandRestriction.RETAILER_REGION_BANNED -> cartItemIssueBuilder.retailerRegionRestrictedItem()
            BrandRestriction.ONLINE_ONLY_RETAILER_BANNED, BrandRestriction.SOCIAL_SELLER_RETAILER_BANNED ->
                cartItemIssueBuilder.retailerPlatformRestrictedItem()
            // Do not create cart item issues for business use buyer restriction.
            // See https://github.com/Faire/backend/pull/240871#pullrequestreview-4052278821
            BrandRestriction.BUSINESS_USE_BUYER_BANNED ->
                throw badRequest("Business use buyer banned restriction is currently not supported")
            BrandRestriction.BRAND_RESTRICTION_UNKNOWN -> throw badRequest("Unknown brand restriction")
        }
    }
}
