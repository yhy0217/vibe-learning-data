package com.faire.carts

import com.faire.carts.validators.CartItemForValidation
import com.faire.carts.validators.RetailerForValidation

internal data class OrderCartValidationParams(
    val cartItems: Set<CartItemForValidation>,
    val retailer: RetailerForValidation?,
    val isForPurchaseOrder: Boolean,
    val isForBrandInvoice: Boolean,
)
