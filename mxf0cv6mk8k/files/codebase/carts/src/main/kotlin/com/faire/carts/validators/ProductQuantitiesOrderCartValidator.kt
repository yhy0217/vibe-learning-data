package com.faire.carts.validators

import com.faire.carts.CartClient.CartValidationResult
import com.faire.carts.OrderCartValidationParams
import com.faire.carts.OrderCartValidator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.proto.data.Order.FailureReason.PRODUCT_MIN_ORDER_QUANTITY
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductQuantitiesOrderCartValidator @Inject constructor() : OrderCartValidator {
    override fun validateCartItemsForOrder(validationParams: OrderCartValidationParams): CartValidationResult? {
        // Invoice and purchase orders can bypass minimum quantities since they are captured by the maker
        if (validationParams.isForBrandInvoice || validationParams.isForPurchaseOrder) {
            return null
        }

        val failedBrandTokens = mutableSetOf<Token<BRAND>>()
        for (item in validationParams.cartItems) {
            // open sizing moq is checked below
            if (item.product.isOpenSizing) continue

            // Don't apply min order quantity checks to items that are part of a prepack
            if (item.productCollectionToken != null) continue

            // Minimum order quantity is the max of applied customizations or the product.
            val appliedCustomizations = item.appliedCustomizations

            val customizationMinOrderQuantity = if (appliedCustomizations.isNotEmpty()) {
                appliedCustomizations.maxOf { it.minOrderQuantity }
            } else {
                null
            }

            val moq = customizationMinOrderQuantity ?: item.product.minOrderQuantity
            if (item.quantity in 1 until moq) {
                failedBrandTokens.add(item.brandToken)
            }
        }

        // Validate per style minimum order quantity
        val itemsWithInsufficientQuantity = OpenSizingCartItemQuantityChecker.findCartItemsWithInsufficientQuantity(
            validationParams.cartItems,
        )

        failedBrandTokens.addAll(itemsWithInsufficientQuantity.mapToSet { it.brandToken })

        return if (failedBrandTokens.isNotEmpty()) {
            CartValidationResult(PRODUCT_MIN_ORDER_QUANTITY, failedBrandTokens)
        } else {
            null
        }
    }
}
