package com.faire.catalogs.persistence.service

import com.faire.catalogs.inventory.api.ProductOptionTokenFetcher
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogProductOptionTokenFetcher @Inject constructor(
    private val transactor: Transactor,
) : ProductOptionTokenFetcher {
    override fun getTokensByBrandCodes(
        brandToken: Token<BRAND>,
        brandCodes: Collection<String>,
    ): Map<String, List<Token<PRODUCT_OPTION>>> {
        return transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.getTokensByBrandCodes(session, brandToken, brandCodes)
        }
    }
}
