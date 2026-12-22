package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnRestrictions.gt
import com.faire.yawn.query.YawnRestrictions.isNull
import org.joda.time.DateTime

internal object RetailerBrandVisitQueries : EntityQueries<DbRetailerBrandVisit>(DbRetailerBrandVisit::class.java) {
    fun getMostRecentVisitedBrandTokens(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        limit: Int = 10,
        visitedAfter: DateTime? = null,
    ): List<Token<TokenType.BRAND>> {
        return session.createYawnProjectedCriteria(DbRetailerBrandVisitTable) { retailerBrandVisit ->
            addEq(retailerBrandVisit.cid.retailerToken, retailerToken)
            if (visitedAfter != null) {
                addGe(retailerBrandVisit.lastVisitedAt, visitedAfter)
            }
            addOr(
                isNull(retailerBrandVisit.lastDismissedAt),
                gt(nullable(retailerBrandVisit.lastVisitedAt), retailerBrandVisit.lastDismissedAt),
            )
            orderDesc(retailerBrandVisit.lastVisitedAt)
            project(retailerBrandVisit.cid.brandToken)
        }.maxResults(limit).list()
    }

    fun getMostRecentVisitedBrandTokensWithTimestamps(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        limit: Int = 10,
    ): Map<Token<TokenType.BRAND>, DateTime> {
        return session.createYawnProjectedCriteria(DbRetailerBrandVisitTable) { retailerBrandVisit ->
            addEq(retailerBrandVisit.cid.retailerToken, retailerToken)
            addOr(
                isNull(retailerBrandVisit.lastDismissedAt),
                gt(nullable(retailerBrandVisit.lastVisitedAt), retailerBrandVisit.lastDismissedAt),
            )
            orderDesc(retailerBrandVisit.lastVisitedAt)
            project(YawnProjections.pair(retailerBrandVisit.cid.brandToken, retailerBrandVisit.lastVisitedAt))
        }.maxResults(limit).list().toMap()
    }
}
