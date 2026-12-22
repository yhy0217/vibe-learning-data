package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT_REQUEST
import com.faire.common.TokenType.RETAILER
import com.faire.common.applyIfNotNull
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.ExclusivityAgreementRequest
import com.faire.yawn.project.YawnProjections

internal object ExclusivityAgreementRequestQueries :
    EntityWithTokenQueries<DbExclusivityAgreementRequest, EXCLUSIVITY_AGREEMENT_REQUEST>(
        DbExclusivityAgreementRequest::class.java,
    ) {
    private val PENDING_STATES = setOf(
        ExclusivityAgreementRequest.State.REQUESTED,
        ExclusivityAgreementRequest.State.WAITING_ON_BRAND,
        ExclusivityAgreementRequest.State.WAITING_ON_RETAILER,
    )

    fun findPendingRequestBrandTokensForRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>? = null,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbExclusivityAgreementRequestTable) { request ->
            addEq(request.retailerToken, retailerToken)
            addIn(request.state, PENDING_STATES)
            applyIfNotNull(brandTokens) {
                addIn(request.brandToken, it)
            }
            project(request.brandToken)
        }.set()
    }

    fun findPendingRequestStatesForRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, ExclusivityAgreementRequest.State> {
        return session.createYawnProjectedCriteria(DbExclusivityAgreementRequestTable) { request ->
            addEq(request.retailerToken, retailerToken)
            addIn(request.state, PENDING_STATES)
            addIn(request.brandToken, brandTokens)
            project(YawnProjections.pair(request.brandToken, request.state))
        }.list().toMap()
    }
}
