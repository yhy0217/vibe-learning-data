// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER

interface BackInStockSubscriber {
    fun watchProduct(retailerToken: Token<RETAILER>, userToken: Token<USER>, productToken: Token<PRODUCT>)

    fun watchProductOption(
        retailerToken: Token<RETAILER>,
        userToken: Token<USER>,
        productOptionToken: Token<PRODUCT_OPTION>,
    )

    fun unwatchProductOption(
        retailerToken: Token<RETAILER>,
        userToken: Token<USER>,
        productOptionToken: Token<PRODUCT_OPTION>,
    )

    fun getProductOptionsWithExistingSubscription(
        retailerToken: Token<RETAILER>,
        userToken: Token<USER>,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Set<String>
}
