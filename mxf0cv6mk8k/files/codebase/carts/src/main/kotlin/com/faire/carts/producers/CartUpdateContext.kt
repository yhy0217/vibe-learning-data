package com.faire.carts.producers

import com.faire.carts.v2.CartRetailer

internal data class CartUpdateContext(
    val cartRetailer: CartRetailer?,
    val isForBrandInvoice: Boolean,
    val isForPurchaseOrder: Boolean,
    val bypassPreorderViewFilter: Boolean,
)
