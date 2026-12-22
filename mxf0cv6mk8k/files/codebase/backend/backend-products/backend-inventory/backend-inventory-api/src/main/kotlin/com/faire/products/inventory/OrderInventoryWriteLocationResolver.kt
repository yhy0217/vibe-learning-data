// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.products.inventory

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.persistence.ReadSession

interface OrderInventoryWriteLocationResolver {
    fun resolve(
        session: ReadSession,
        brandToken: Token<BRAND>,
        orderInventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ): Token<INVENTORY_LOCATION>?
}
