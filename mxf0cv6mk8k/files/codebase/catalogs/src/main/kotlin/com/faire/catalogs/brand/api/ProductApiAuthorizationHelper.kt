package com.faire.catalogs.brand.api

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.session.SessionData

interface ProductApiAuthorizationHelper {
    fun checkCallerAccessToProduct(
        productToken: Token<PRODUCT>,
        sessionData: SessionData,
    )

    fun checkCallerAccessToProducts(
        brandToken: Token<BRAND>,
        productTokens: Collection<Token<PRODUCT>>,
    )

    /**
     * Rejects the entire batch with not found if any product is missing or belongs to another brand.
     * This lets callers reserve empty results for products they actually loaded.
     */
    fun checkCallerAccessToAllProducts(
        brandToken: Token<BRAND>,
        productTokens: Collection<Token<PRODUCT>>,
    )

    fun checkCallerAccessToOptions(
        brandToken: Token<BRAND>,
        optionTokens: Collection<Token<PRODUCT_OPTION>>,
    )
}
