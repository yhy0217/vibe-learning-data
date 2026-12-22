package com.faire.carts.producers

import com.faire.carts.v2.CartProductCustomization
import com.faire.carts.v2.CartProductForCartUpdate
import com.faire.carts.v2.CartProductOptionForCartUpdate
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_OPTION

internal data class CartUpdateProductData(
    val productOptionTokenToProductOption: Map<Token<PRODUCT_OPTION>, CartProductOptionForCartUpdate>,
    val productTokenToProduct: Map<Token<PRODUCT>, CartProductForCartUpdate>,
)

internal data class CartUpdateCustomizationData(
    val productCustomizations: Map<Token<PRODUCT_CUSTOMIZATION>, CartProductCustomization>,
)
