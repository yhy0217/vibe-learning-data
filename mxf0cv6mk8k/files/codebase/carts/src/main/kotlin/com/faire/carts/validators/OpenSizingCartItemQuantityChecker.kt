package com.faire.carts.validators

import com.faire.carts.CartItemGroupKey
import com.faire.carts.UpdateRequestCartItem
import com.faire.carts.persistence.DbCartItem
import com.faire.carts.sortedCanonically
import com.faire.carts.toCartItemCustomizationKey
import com.faire.carts.v2.CartProductForCartUpdate
import com.faire.carts.v2.CartProductOptionForCartUpdate
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession

internal object OpenSizingCartItemQuantityChecker {
    private val logger = Logger.getLogger(ProductArea.CART)

    data class InsufficientMOQCartItemGroup(
        val cartItemGroupKey: CartItemGroupKey,
        val minOrderQuantity: Long,
    )

    fun validateChangingCartItemMinOrderQuantity(
        session: WriteSession,
        dbCartItems: Collection<DbCartItem>,
        changingCartItems: List<UpdateRequestCartItem>,
        productOptionTokenToProductOptions: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
        productTokenToProducts: Map<Token<PRODUCT>, CartProductForCartUpdate>,
        styleKeysByProductOptionToken: Map<Token<PRODUCT_OPTION>, String?>,
    ): List<InsufficientMOQCartItemGroup> {
        val cartItemsByStyle = changingCartItems
            .filter {
                OpenSizingCartItemGrouping.isOpenSizingRequestItem(
                    it,
                    productOptionTokenToProductOptions,
                    productTokenToProducts,
                )
            }
            .groupBy {
                OpenSizingCartItemGrouping.groupKeyForRequestItem(
                    item = it,
                    productOptionTokenToProductOptions = productOptionTokenToProductOptions,
                    styleKeysByProductOptionToken = styleKeysByProductOptionToken,
                )
            }

        return cartItemsByStyle.mapNotNull { (key, cartItems) ->
            val productOption = productOptionTokenToProductOptions.getValue(cartItems.first().productOptionToken)
            val product = productTokenToProducts.getValue(productOption.productToken)
            val minOrderQuantity = getApplicableMinOrderQuantity(product, key)

            if (minOrderQuantity == 0L) {
                return@mapNotNull null
            }

            val updatedOptionTokens = cartItems.mapToSet { it.productOptionToken }

            val updatedQuantity = cartItems.sumOf { it.quantity }
            val leanCartItemsForValidation = OpenSizingCartItemGrouping.loadExistingRowsForGrouping(
                session = session,
                dbCartItems = dbCartItems,
                styleKeysByProductOptionToken = styleKeysByProductOptionToken,
            )
            val unchangedQuantity = leanCartItemsForValidation.asSequence()
                .filter { it.toCartItemGroupKey() == key }
                .filterNot { it.productOptionToken in updatedOptionTokens }
                .sumOf { it.quantity }

            val totalQuantity = updatedQuantity + unchangedQuantity
            if (totalQuantity in 1 until minOrderQuantity) {
                return@mapNotNull InsufficientMOQCartItemGroup(key, minOrderQuantity)
            }

            return@mapNotNull null
        }
    }

    fun findCartItemsWithInsufficientQuantity(
        allCartItems: Collection<CartItemForValidation>,
    ): Collection<CartItemForValidation> {
        val invalidQuantityItems = mutableListOf<CartItemForValidation>()
        val itemsPerStyle = allCartItems
            .filter { it.productCollectionToken == null }
            .filter { it.product.isOpenSizing }
            .groupBy { it.toCartItemGroupKey() }

        val logEntries = mutableListOf<Map<String, Any>>()
        for ((_, cartItems) in itemsPerStyle) {
            val totalQuantity = cartItems.sumOf { it.quantity }
            val product = cartItems.first().product

            val minOrderQuantity = OpenSizingMinOrderQuantityResolver.resolve(
                perStyleMinOrderQuantity = product.perStyleMinOrderQuantity,
                appliedCustomizations = cartItems.flatMap { it.appliedCustomizations },
            )
            if (totalQuantity < minOrderQuantity) {
                invalidQuantityItems.addAll(cartItems)
                logEntries.add(
                    mapOf(
                        "productToken" to cartItems.first().product.token,
                        "cartItemTokens" to cartItems.mapToSet { it.token },
                        "productOptionTokens" to cartItems.mapToSet { it.productOption.token },
                        "quantities" to cartItems.mapToSet { it.quantity },
                        "totalQuantity" to totalQuantity,
                        "perStyleMinOrderQuantity" to product.perStyleMinOrderQuantity,
                        "minOrderQuantity" to minOrderQuantity,
                    ),
                )
            }
        }

        if (logEntries.isNotEmpty()) {
            logger.info(
                "Cart items found with insufficient open sizing quantity",
                CustomLogDetails.metadata("items" to logEntries),
            )
        }

        return invalidQuantityItems
    }

    private fun getApplicableMinOrderQuantity(
        product: CartProductForCartUpdate,
        key: CartItemGroupKey,
    ): Long {
        val appliedCustomizations = product.customizations.filter { customization ->
            key.cartItemCustomizationKeys.any { it.productCustomizationToken == customization.token }
        }
        return OpenSizingMinOrderQuantityResolver.resolve(product.perStyleMinOrderQuantity, appliedCustomizations)
    }
}

private fun CartItemForValidation.toCartItemGroupKey(): CartItemGroupKey {
    return CartItemGroupKey(
        productToken = product.token,
        styleKey = productOption.styleKey,
        cartItemCustomizationKeys = customizations.map { it.toCartItemCustomizationKey() }.sortedCanonically(),
    )
}
