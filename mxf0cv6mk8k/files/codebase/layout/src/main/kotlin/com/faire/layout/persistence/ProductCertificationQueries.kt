package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object ProductCertificationQueries : EntityWithTokenQueries<
    DbProductCertification,
    TokenType.PRODUCT_CERTIFICATION,
    >(DbProductCertification::class.java) {
    fun findActiveByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Set<DbProductCertification> {
        return session.createYawnCriteria(DbProductCertificationTable) { productCertificationTable ->
            addIn(productCertificationTable.productToken, productTokens)
            addIsNull(productCertificationTable.deletedAt)
        }.set()
    }
}
