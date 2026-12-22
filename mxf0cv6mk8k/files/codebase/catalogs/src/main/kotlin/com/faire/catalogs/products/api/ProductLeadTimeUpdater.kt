package com.faire.catalogs.products.api

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.data.ProductLeadTimeConfig

interface ProductLeadTimeUpdater {
    fun updateProductLeadTime(
        productToken: Token<PRODUCT>,
        leadTimeConfig: ProductLeadTimeConfig?,
    )
}
