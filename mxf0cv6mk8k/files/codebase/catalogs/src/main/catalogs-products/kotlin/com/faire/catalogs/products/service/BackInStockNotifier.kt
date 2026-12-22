package com.faire.catalogs.products.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.WriteSession

internal interface BackInStockNotifier {
    fun notifyProduct(session: WriteSession, brandToken: Token<BRAND>, productToken: Token<PRODUCT>)

    fun notifyProductOption(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
    )
}
