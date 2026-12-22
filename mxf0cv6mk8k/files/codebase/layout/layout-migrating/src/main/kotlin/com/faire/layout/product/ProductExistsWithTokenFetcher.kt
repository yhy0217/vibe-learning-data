package com.faire.layout.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession

/**
 * Fetcher to check if a product exists with the given token.
 * A lean implementation of ProductsQueries to be used in scenarios where only existence check is needed.
 */
interface ProductExistsWithTokenFetcher {
    /**
     * Checks if a product exists with the given token.
     *
     * @param session The read session to use for the query.
     * @param token The token to check for existence.
     * @return True if a product exists with the given token, false otherwise.
     */
    fun existsWithToken(
        session: ReadSession,
        token: Token<PRODUCT>,
    ): Boolean
}
