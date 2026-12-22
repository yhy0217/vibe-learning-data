package com.faire.product

import com.faire.catalogs.products.createProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE

fun ServiceEventFixture.createForSaleProduct(brandToken: Token<BRAND>): Token<PRODUCT> =
    createProduct(brandToken = brandToken, lifecycleState = PUBLISHED, saleState = FOR_SALE).token
