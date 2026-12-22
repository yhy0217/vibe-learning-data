package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.RETAILER
import com.faire.common.applyIfNotNull
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.`data`.ExclusivityAgreement

object ExclusivityAgreementQueries : EntityWithTokenQueries<DbExclusivityAgreement, EXCLUSIVITY_AGREEMENT>(
    DbExclusivityAgreement::class.java,
) {
    fun findActiveExclusivityAgreementsBrandTokensForRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>? = null,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbExclusivityAgreementTable) { exclusivityAgreement ->
            addIn(exclusivityAgreement.state, setOf(ExclusivityAgreement.State.ACTIVE, ExclusivityAgreement.State.PENDING))
            addEq(exclusivityAgreement.retailerToken, retailerToken)
            applyIfNotNull(brandTokens) {
                addIn(exclusivityAgreement.brandToken, it)
            }
            project(exclusivityAgreement.brandToken)
        }.set()
    }
}
