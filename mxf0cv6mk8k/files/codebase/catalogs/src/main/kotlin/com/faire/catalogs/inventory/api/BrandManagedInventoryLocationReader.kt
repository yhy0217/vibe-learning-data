package com.faire.catalogs.inventory.api

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.persistence.ReadSession

interface BrandManagedInventoryLocationReader {
    fun findBrandManagedLocationTokenInSession(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Token<INVENTORY_LOCATION>?
}
