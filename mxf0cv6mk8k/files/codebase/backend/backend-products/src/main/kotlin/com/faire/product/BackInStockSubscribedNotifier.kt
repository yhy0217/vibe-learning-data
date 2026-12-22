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

internal interface BackInStockSubscribedNotifier {
    fun notifySubscribed(
        userToken: Token<USER>,
        retailerToken: Token<RETAILER>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>?,
    )
}
