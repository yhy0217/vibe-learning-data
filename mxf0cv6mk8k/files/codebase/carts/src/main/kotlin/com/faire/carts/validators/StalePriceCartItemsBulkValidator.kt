package com.faire.carts.validators

import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.carts.pricing.CartItemPriceProvider
import com.faire.carts.pricing.CartProductCustomizationPriceProvider
import com.faire.carts.repositories.toCartItemForPriceProvider
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.proto.data.CartItemIssue
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class StalePriceCartItemsBulkValidator @Inject constructor(
    private val cartItemPriceProvider: CartItemPriceProvider,
    private val cartItemIssueBuilder: CartItemIssueBuilder,
    private val cartProductCustomizationPriceProvider: CartProductCustomizationPriceProvider,
) : CartItemsBulkValidator {
    override fun validateAndCreateIssues(
        cartItemsToValidate: Collection<CartItemForValidation>,
        cartItemSuperset: Set<CartItemForValidation>,
        retailer: CartRetailer,
    ): Map<Token<CART_ITEM>, CartItemIssue> {
        val nonPrePackCartItems = getCartItemsForValidation(cartItemsToValidate)

        val cartItemIssues = mutableMapOf<Token<CART_ITEM>, CartItemIssue>()
        val productCustomizationPrices = cartProductCustomizationPriceProvider.get(
            productCustomizations = cartItemsToValidate.mapNotNull { it.appliedCustomizations.singleOrNull() },
            retailerCountry = retailer.country,
        )

        val (validCartItems, invalidCartItems) = nonPrePackCartItems.partition { cartItem ->
            cartItem.appliedCustomizations.singleOrNull()?.token?.let { productCustomizationToken ->
                productCustomizationPrices[productCustomizationToken] != null
            } ?: true
        }

        // if there are invalid customization items, we return cartItemIssue as action REMOVE
        if (invalidCartItems.isNotEmpty()) {
            cartItemIssues += invalidCartItems.associate { it.token to cartItemIssueBuilder.customizationInactive() }
        }

        val cartItemTokenToRetailerPrice = cartItemPriceProvider.getPrices(
            cartItems = validCartItems.map { it.toCartItemForPriceProvider() },
            retailerCountry = retailer.country,
        )
        for (cartItem in validCartItems) {
            val retailerPrice = cartItemTokenToRetailerPrice[cartItem.token]
            if (retailerPrice != null && cartItem.singleItemPrice != retailerPrice.wholesalePrice) {
                cartItemIssues[cartItem.token] = cartItemIssueBuilder.stalePrice(
                    fromValue = cartItem.singleItemPrice,
                    toValue = retailerPrice.wholesalePrice!!,
                    retailerCurrency = retailer.currencyUnit!!,
                    retailerCountry = retailer.country,
                    localeKey = retailer.localeKey,
                )
            }
        }
        return cartItemIssues
    }

    private fun getCartItemsForValidation(
        cartItems: Collection<CartItemForValidation>,
    ): Collection<CartItemForValidation> {
        return cartItems.filter { !it.isPrePack }
    }
}
