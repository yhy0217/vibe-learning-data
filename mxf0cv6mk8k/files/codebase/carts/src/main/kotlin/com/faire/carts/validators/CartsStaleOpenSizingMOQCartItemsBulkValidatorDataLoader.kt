package com.faire.carts.validators

import com.faire.carts.CartItemGroupKeyFactory
import com.faire.carts.availability.CartItemAvailabilityResolver
import com.faire.carts.availability.FilterInputData
import com.faire.carts.persistence.CartQueries
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.v2.CartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireAdapter
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsStaleOpenSizingMOQCartItemsBulkValidatorDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val cartProductLoader: CartProductLoader,
    private val cartItemAvailabilityResolver: CartItemAvailabilityResolver,
    private val cartItemGroupKeyFactory: CartItemGroupKeyFactory,
) : StaleOpenSizingMOQCartItemsBulkValidator.DataLoader {
    override fun findAllRelatedOpenSizingItems(
        cartToken: Token<CART>,
        retailerToken: Token<RETAILER>,
        productTokens: List<Token<PRODUCT>>,
    ): List<CartItemForStaleOpenSizingMOQCartItemsBulkValidator> {
        val filterInputsAndCartItems = transactor.callPrimaryReadOnly { session ->
            CartQueries.findOpenSizingItemsForProducts(session, cartToken, productTokens).map { dbCartItem ->
                dbCartItem.toCartItemAvailabilityFilterInput() to
                    dbCartItem.toCartItemForStaleOpenSizingMOQCartItemsBulkValidator(wireAdapter)
            }
        }

        val availabilityFilter = cartItemAvailabilityResolver.resolveForLoadedItems(
            cartToken = cartToken,
            retailerToken = retailerToken,
            filterInputs = filterInputsAndCartItems.map { (filterInput, _) -> filterInput },
        )

        return filterInputsAndCartItems
            .filterNot { (filterInput, _) ->
                availabilityFilter.excludes(filterInput.productOptionToken, filterInput.productCollectionToken)
            }
            .map { (_, cartItem) -> cartItem }
    }

    override fun getProductOptionTokenToStyleKey(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        localeKey: LocaleKey,
    ): Map<Token<PRODUCT_OPTION>, String?> {
        val legacyStyleNames = cartProductLoader
            .loadCartProductOptionsForRetrieval(productOptionTokens, localeKey)
            .mapValues { it.value.styleName }

        return cartItemGroupKeyFactory.styleKeysForRetrieval(
            legacyStyleNamesByProductOptionToken = legacyStyleNames,
        )
    }
}

private fun DbCartItem.toCartItemAvailabilityFilterInput(): FilterInputData {
    return FilterInputData(
        cartItemToken = token,
        productOptionToken = productOptionToken,
        productToken = productToken,
        productCollectionToken = productCollectionToken,
    )
}

private fun DbCartItem.toCartItemForStaleOpenSizingMOQCartItemsBulkValidator(wireAdapter: WireAdapter):
    CartItemForStaleOpenSizingMOQCartItemsBulkValidator {
    return CartItemForStaleOpenSizingMOQCartItemsBulkValidator(
        token = token,
        productToken = productToken,
        productOptionToken = productOptionToken,
        customizations = customizations.map { wireAdapter.toWire(it) },
        appliedCustomizations = appliedCustomizations.map { it.toCartProductCustomization(wireAdapter) },
        quantity = quantity,
        productPerStyleMinOrderQuantity = product.perStyleMinOrderQuantity,
    )
}
