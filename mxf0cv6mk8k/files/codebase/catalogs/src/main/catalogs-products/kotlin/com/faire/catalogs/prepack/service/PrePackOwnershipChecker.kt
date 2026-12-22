package com.faire.catalogs.prepack.service

import com.faire.catalogs.persistence.prepack.queries.ProductCollectionQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Checks if the brand has ownership of the prepack.
 */
@Singleton
@TagProductArea(ProductArea.PREPACKS)
internal class PrePackOwnershipChecker @Inject internal constructor(
    private val transactor: Transactor,
) {
    fun brandOwnsAllPrepacks(
        brandToken: Token<BRAND>,
        prepackTokens: Set<Token<PREPACK>>,
    ): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            ProductCollectionQueries.brandOwnsAllPrepacks(session, brandToken, prepackTokens)
        }
    }
}
