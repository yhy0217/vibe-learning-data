// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import kotlin.jvm.java

object ProductCertificationQueries : EntityWithTokenQueries<
    DbBackendProductCertification,
    TokenType.PRODUCT_CERTIFICATION,
    >(DbBackendProductCertification::class.java) {
    fun findByProductToken(
        session: ReadSession,
        productToken: Token<TokenType.PRODUCT>,
    ): Set<DbBackendProductCertification> {
        return session.createYawnCriteria(DbBackendProductCertificationTable) { productCertificationTable ->
            addEq(productCertificationTable.productToken, productToken)
        }.set()
    }

    fun findActiveByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<TokenType.PRODUCT>>,
    ): Set<DbBackendProductCertification> {
        return session.createYawnCriteria(DbBackendProductCertificationTable) { productCertificationTable ->
            addIn(productCertificationTable.productToken, productTokens)
            addIsNull(productCertificationTable.deletedAt)
        }.set()
    }
}
