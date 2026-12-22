package com.faire.catalogs.inventory.api

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession

interface BrandReferenceFetcher {
    fun existsWithToken(session: ReadSession, brandToken: Token<BRAND>): Boolean

    fun isFbfBrand(session: ReadSession, brandToken: Token<BRAND>): Boolean
}
