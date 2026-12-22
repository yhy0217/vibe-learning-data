package com.faire.carts.validators

import com.faire.carts.CartItemGroupKey
import com.faire.carts.issues.CartItemIssueBuilder
import com.faire.carts.sortedCanonically
import com.faire.carts.toCartItemCustomizationKey
import com.faire.carts.v2.CartProductCustomization
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.ItemCustomization
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class StaleOpenSizingMOQCartItemsBulkValidator @Inject constructor(
    private val cartItemIssueBuilder: CartItemIssueBuilder,
    private val dataLoader: DataLoader,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : CartItemsBulkValidator {
    override fun validateAndCreateIssues(
        cartItemsToValidate: Collection<CartItemForValidation>,
        cartItemSuperset: Set<CartItemForValidation>,
        retailer: CartRetailer,
    ): Map<Token<CART_ITEM>, CartItemIssue> {
        // retrieve any additional items that are also part of the same open sizing as the items to validate
        val findInvalidItemsResult = findInvalidItems(cartItemsToValidate, retailer.token, localeKeyProvider.get())

        val cartItemIssues = mutableMapOf<Token<CART_ITEM>, CartItemIssue>()

        for (item in findInvalidItemsResult.invalidItems) {
            cartItemIssues[item.cartItemToken] = cartItemIssueBuilder.invalidMOQOpenSizing(item.newMOQ)
        }
        return cartItemIssues
    }

    internal data class FindInvalidItemsResult(
        val invalidItems: Collection<InsufficientMOQOpenSizingItems>,
        val additionalItemsLoadedCount: Int,
    )

    @Trace
    private fun findInvalidItems(
        cartItems: Collection<CartItemForValidation>,
        retailerToken: Token<RETAILER>,
        localeKey: LocaleKey,
    ): FindInvalidItemsResult {
        val cartItemsForOpenSizing = cartItems.filter { it.product.isOpenSizing && !it.isPartOfCollection }
        if (cartItemsForOpenSizing.isEmpty()) {
            return FindInvalidItemsResult(listOf(), 0)
        }

        // retrieve any additional items that are also part of the same open sizing as the items to validate
        val allRelatedOpenSizingItems = dataLoader.findAllRelatedOpenSizingItems(
            cartToken = cartItems.first().cartToken, // all cartItems required to be in the same cart
            retailerToken = retailerToken,
            productTokens = cartItemsForOpenSizing.map { it.product.token },
        )

        val allOpenSizingCartItems = cartItemsForOpenSizing.mapToSet { it.productOption.token } union
            allRelatedOpenSizingItems.mapToSet { it.productOptionToken }

        val styleKeys = dataLoader.getProductOptionTokenToStyleKey(
            productOptionTokens = allOpenSizingCartItems,
            localeKey = localeKey,
        )

        val openSizingItemsToValidateByGroupKey = cartItemsForOpenSizing.groupBy { item ->
            item.toCartItemGroupKey(styleKeys.getValue(item.productOption.token))
        }

        val allRelatedOpenSizingItemsByGroupKey = allRelatedOpenSizingItems
            .groupBy { item -> item.toCartItemGroupKey(styleKeys.getValue(item.productOptionToken)) }
            .filterKeys { it in openSizingItemsToValidateByGroupKey.keys }

        return FindInvalidItemsResult(
            invalidItems = findOpenSizingItemsWithInsufficientQuantity(allRelatedOpenSizingItemsByGroupKey),
            additionalItemsLoadedCount = allRelatedOpenSizingItems.size,
        )
    }

    private fun findOpenSizingItemsWithInsufficientQuantity(
        openSizingItemsByGroupKey: Map<CartItemGroupKey, List<CartItemForStaleOpenSizingMOQCartItemsBulkValidator>>,
    ): Collection<InsufficientMOQOpenSizingItems> {
        val invalidQuantityItems = mutableListOf<InsufficientMOQOpenSizingItems>()

        for ((_, cartItems) in openSizingItemsByGroupKey) {
            val totalQuantity = cartItems.sumOf { it.quantity }
            val minOrderQuantity = OpenSizingMinOrderQuantityResolver.resolve(
                perStyleMinOrderQuantity = cartItems.first().productPerStyleMinOrderQuantity,
                appliedCustomizations = cartItems.flatMap { it.appliedCustomizations },
            )
            if (totalQuantity < minOrderQuantity) {
                invalidQuantityItems.addAll(
                    cartItems.map {
                        InsufficientMOQOpenSizingItems(cartItemToken = it.token, newMOQ = minOrderQuantity)
                    },
                )
            }
        }

        return invalidQuantityItems
    }

    internal interface DataLoader {
        fun findAllRelatedOpenSizingItems(
            cartToken: Token<CART>,
            retailerToken: Token<RETAILER>,
            productTokens: List<Token<PRODUCT>>,
        ): List<CartItemForStaleOpenSizingMOQCartItemsBulkValidator>

        /**
         * The grouping identity per option. [localeKey] still selects the legacy style name this validation
         * grouped on before the derived key existed, which is what it gets back while the switch is off.
         */
        fun getProductOptionTokenToStyleKey(
            productOptionTokens: Set<Token<PRODUCT_OPTION>>,
            localeKey: LocaleKey,
        ): Map<Token<PRODUCT_OPTION>, String?>
    }
}

internal data class CartItemForStaleOpenSizingMOQCartItemsBulkValidator(
    val token: Token<CART_ITEM>,
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>,
    val customizations: List<ItemCustomization>,
    val appliedCustomizations: List<CartProductCustomization>,
    val quantity: Long,
    val productPerStyleMinOrderQuantity: Long,
)

internal data class InsufficientMOQOpenSizingItems(
    val cartItemToken: Token<CART_ITEM>,
    val newMOQ: Long,
)

private fun CartItemForValidation.toCartItemGroupKey(styleKey: String?): CartItemGroupKey {
    return CartItemGroupKey(
        productToken = product.token,
        styleKey = styleKey,
        cartItemCustomizationKeys = customizations.map { it.toCartItemCustomizationKey() }.sortedCanonically(),
    )
}

private fun CartItemForStaleOpenSizingMOQCartItemsBulkValidator.toCartItemGroupKey(styleKey: String?):
    CartItemGroupKey {
    return CartItemGroupKey(
        productToken = productToken,
        styleKey = styleKey,
        cartItemCustomizationKeys = customizations.map { it.toCartItemCustomizationKey() }.sortedCanonically(),
    )
}
