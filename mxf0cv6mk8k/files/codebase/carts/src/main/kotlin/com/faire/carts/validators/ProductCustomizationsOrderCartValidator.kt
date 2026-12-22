package com.faire.carts.validators

import com.faire.carts.CartClient.CartValidationResult
import com.faire.carts.OrderCartValidationParams
import com.faire.carts.OrderCartValidator
import com.faire.carts.metrics.CustomizationOrderValidationFailureMetric
import com.faire.carts.metrics.CustomizationOrderValidationFailureMetric.FailureReason
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.Order.FailureReason.CUSTOMIZATION_INACTIVE
import com.faire.proto.data.Order.FailureReason.REQUIRED_CUSTOMIZATION_MISSING
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductCustomizationsOrderCartValidator @Inject internal constructor(
    private val missingRequiredCustomizationCartItemValidator: MissingRequiredCustomizationCartItemValidator,
) : OrderCartValidator {
    override fun validateCartItemsForOrder(validationParams: OrderCartValidationParams): CartValidationResult? {
        val inactiveResult = validateActiveProductCustomizations(validationParams.cartItems)
        if (inactiveResult != null) {
            recordFailure(FailureReason.CUSTOMIZATION_INACTIVE, validationParams.isForBrandInvoice)
            return inactiveResult
        }

        if (validationParams.isForBrandInvoice) return null

        val requiredResult = validateRequiredProductCustomizations(validationParams.cartItems, validationParams.retailer)
        if (requiredResult != null) {
            recordFailure(FailureReason.REQUIRED_CUSTOMIZATION_MISSING, validationParams.isForBrandInvoice)
        }
        return requiredResult
    }

    private fun recordFailure(failureReason: FailureReason, isForBrandInvoice: Boolean) {
        CustomizationOrderValidationFailureMetric.increment(
            CustomizationOrderValidationFailureMetric.Labels.FAILURE_REASON withValue failureReason,
            CustomizationOrderValidationFailureMetric.Labels.IS_BRAND_INVOICE withValue isForBrandInvoice,
        )
    }

    private fun validateActiveProductCustomizations(
        cartItems: Set<CartItemForValidation>,
    ): CartValidationResult? {
        val failedBrandTokens = mutableSetOf<Token<BRAND>>()
        for (item in cartItems) {
            if (item.appliedCustomizations.any { !it.active }) {
                failedBrandTokens.add(item.brandToken)
            }
        }

        if (failedBrandTokens.isNotEmpty()) {
            return CartValidationResult(CUSTOMIZATION_INACTIVE, failedBrandTokens)
        }

        return null
    }

    private fun validateRequiredProductCustomizations(
        cartItems: Set<CartItemForValidation>,
        retailer: RetailerForValidation?,
    ): CartValidationResult? {
        val failedBrandTokens = mutableSetOf<Token<BRAND>>()
        for (item in cartItems) {
            if (missingRequiredCustomizationCartItemValidator.match(item, retailer)) {
                failedBrandTokens.add(item.brandToken)
            }
        }

        if (failedBrandTokens.isNotEmpty()) {
            return CartValidationResult(REQUIRED_CUSTOMIZATION_MISSING, failedBrandTokens)
        }

        return null
    }
}
