// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductRelativePositionCRUDService @Inject constructor(
    private val dbProductRelativePositionFactory: DbProductRelativePosition.Factory,
) {
    fun create(
        session: WriteSession,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        makerRelativePosition: Long,
    ) {
        dbProductRelativePositionFactory.create(session, brandToken, productToken, makerRelativePosition)
    }

    fun findByProductToken(session: ReadSession, productToken: Token<PRODUCT>): DbProductRelativePosition? {
        return ProductRelativePositionQueries.findByProductToken(session, productToken)
    }

    fun findByProductTokens(
        session: ReadSession,
        productTokens: List<Token<PRODUCT>>,
    ): List<DbProductRelativePosition> {
        return ProductRelativePositionQueries.findByProductTokens(session, productTokens)
    }
}
