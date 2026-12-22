package com.faire.catalogs.brand.inventory.service

import com.faire.catalogs.inventory.api.BrandReferenceFetcher
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogsBrandReferenceFetcher @Inject constructor() : BrandReferenceFetcher {
    override fun existsWithToken(session: ReadSession, brandToken: Token<TokenType.BRAND>): Boolean =
        BrandQueries.existsWithToken(session, brandToken)

    override fun isFbfBrand(session: ReadSession, brandToken: Token<TokenType.BRAND>): Boolean =
        BrandQueries.findByTokenOrNull(session, brandToken)?.isFbfBrand == true
}
