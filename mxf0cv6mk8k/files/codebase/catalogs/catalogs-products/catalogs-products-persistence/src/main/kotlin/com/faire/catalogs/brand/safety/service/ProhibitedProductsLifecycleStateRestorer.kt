package com.faire.catalogs.brand.safety.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.data.Product

interface ProhibitedProductsLifecycleStateRestorer {
    fun restore(productToken: Token<PRODUCT>, lifecycleStateBeforeRejection: Product.LifecycleState)
}
