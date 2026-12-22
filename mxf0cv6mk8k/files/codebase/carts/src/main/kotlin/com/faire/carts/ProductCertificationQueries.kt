package com.faire.carts

import com.faire.carts.persistence.DbCartProductCertification
import com.faire.carts.persistence.DbCartProductCertificationTable
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import kotlin.jvm.java

object ProductCertificationQueries : EntityWithTokenQueries<
    DbCartProductCertification,
    TokenType.PRODUCT_CERTIFICATION,
    >(DbCartProductCertification::class.java) {
    fun findByProductToken(
        session: ReadSession,
        productToken: Token<TokenType.PRODUCT>,
    ): Set<DbCartProductCertification> {
        return session.createYawnCriteria(DbCartProductCertificationTable) { productCertificationTable ->
            addEq(productCertificationTable.productToken, productToken)
        }.set()
    }
}
