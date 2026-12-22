// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.WriteSession

interface ProductArrangementManager {
    fun arrangeProductsTopDown(
        brandToken: Token<BRAND>,
        productTokens: List<Token<PRODUCT>>,
    )

    fun setNewProductPosition(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
    )
}
