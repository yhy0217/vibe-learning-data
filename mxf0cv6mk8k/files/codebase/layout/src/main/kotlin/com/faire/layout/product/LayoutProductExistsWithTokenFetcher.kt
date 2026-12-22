package com.faire.layout.product

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.layout.persistence.ProductsQueries
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutProductExistsWithTokenFetcher @Inject constructor() : ProductExistsWithTokenFetcher {
    override fun existsWithToken(
        session: ReadSession,
        token: Token<TokenType.PRODUCT>,
    ): Boolean {
        return ProductsQueries.existsWithToken(
            session = session,
            token = token,
        )
    }
}
