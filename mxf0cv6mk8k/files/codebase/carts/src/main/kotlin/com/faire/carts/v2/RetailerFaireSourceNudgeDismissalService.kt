package com.faire.carts.v2

import com.faire.carts.persistence.DbRetailerFaireSourceNudgeDismissal
import com.faire.carts.persistence.RetailerFaireSourceNudgeDismissalQueries
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerFaireSourceNudgeDismissalService @Inject constructor(
    private val clock: Clock,
    private val transactor: Transactor,
) {
    fun recordDismissal(retailerToken: Token<RETAILER>) {
        val dismissedAt = clock.currentDateTime()
        transactor.callPrimary { session ->
            val dbRetailerFaireSourceNudgeDismissal = RetailerFaireSourceNudgeDismissalQueries
                .singleOrNullByRetailerToken(session, retailerToken)

            if (dbRetailerFaireSourceNudgeDismissal != null) {
                dbRetailerFaireSourceNudgeDismissal.dismissedAt = dismissedAt
                session.update(dbRetailerFaireSourceNudgeDismissal)
            } else {
                DbRetailerFaireSourceNudgeDismissal.Factory.create(
                    session = session,
                    retailerToken = retailerToken,
                    dismissedAt = dismissedAt,
                )
            }
        }
    }
}
