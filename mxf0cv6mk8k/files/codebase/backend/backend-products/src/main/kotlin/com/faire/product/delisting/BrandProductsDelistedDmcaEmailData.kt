// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.delisting

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.product_delisting.DelistedProduct

/** Data for BRAND_PRODUCTS_DELISTED_DMCA email */
data class BrandProductsDelistedDmcaEmailData(
    val brandToken: Token<BRAND>,
    val delistedProductTokens: List<Token<PRODUCT>>,
    val delistReason: DelistedProduct.Reason,
    val reportingPartyName: String? = null,
)
