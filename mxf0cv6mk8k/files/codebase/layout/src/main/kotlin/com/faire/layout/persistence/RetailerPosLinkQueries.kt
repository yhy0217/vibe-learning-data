package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_POS_RETAILER_LINK
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shop_integration.RetailerPosLinkEvent
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.yawn.project.YawnProjections

internal object RetailerPosLinkQueries : EntityQueries<DbRetailerPosLink>(DbRetailerPosLink::class.java) {
    fun hasActiveLink(session: ReadSession, retailerToken: Token<RETAILER>): Boolean {
        return session.createYawnCriteria(DbRetailerPosLinkTable) { retailerLinks ->
            addEq(retailerLinks.retailerToken, retailerToken)
            addEq(retailerLinks.status, RetailerPosLinkEvent.Status.LINKED)
        }.exists()
    }

    fun findLinkedPosTypeAndLinkToken(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): Pair<RetailerPosType, Token<RETAILER_POS_RETAILER_LINK>>? {
        return session.createYawnProjectedCriteria(DbRetailerPosLinkTable) { retailerLinks ->
            addEq(retailerLinks.retailerToken, retailerToken)
            addEq(retailerLinks.status, RetailerPosLinkEvent.Status.LINKED)
            project(YawnProjections.pair(retailerLinks.posType, retailerLinks.retailerLinkToken))
        }.uniqueResult()
    }
}
