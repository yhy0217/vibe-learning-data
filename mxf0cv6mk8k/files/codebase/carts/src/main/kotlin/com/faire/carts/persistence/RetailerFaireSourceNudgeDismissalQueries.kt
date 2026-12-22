package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object RetailerFaireSourceNudgeDismissalQueries {
    fun singleOrNullByRetailerToken(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): DbRetailerFaireSourceNudgeDismissal? {
        return session.createYawnCriteria(DbRetailerFaireSourceNudgeDismissalTable) { dismissals ->
            addEq(dismissals.retailerToken, retailerToken)
        }.uniqueResult()
    }
}
