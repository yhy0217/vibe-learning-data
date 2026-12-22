package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.replicated.entities.DbProductCertification
import com.faire.catalogs.persistence.replicated.entities.DbProductCertificationTable
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object ProductCertificationQueries : EntityWithTokenQueries<
    DbProductCertification,
    TokenType.PRODUCT_CERTIFICATION,
    >(DbProductCertification::class.java) {
    fun findByProductToken(session: ReadSession, productToken: Token<TokenType.PRODUCT>): Set<DbProductCertification> {
        return session.createYawnCriteria(DbProductCertificationTable) { productCertificationTable ->
            addEq(productCertificationTable.productToken, productToken)
        }.set()
    }

    fun findActiveByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<TokenType.PRODUCT>>,
    ): List<DbProductCertification> {
        return session.createYawnCriteria(DbProductCertificationTable) { productCertificationTable ->
            addIn(productCertificationTable.productToken, productTokens)
            addIsNull(productCertificationTable.deletedAt)
        }.list()
    }
}
