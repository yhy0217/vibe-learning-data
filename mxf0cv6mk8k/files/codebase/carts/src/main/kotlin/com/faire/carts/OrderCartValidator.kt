package com.faire.carts

import com.faire.carts.CartClient.CartValidationResult

/**
 * Used at order-time to confirm there are no cart item issues
 */
internal interface OrderCartValidator {
    fun validateCartItemsForOrder(validationParams: OrderCartValidationParams): CartValidationResult?
}
