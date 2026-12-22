package com.faire.promocodes.rules

import com.faire.carts.persistence.DbOfferTable
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.protos.RetailerOfferNames.FIRST_ORDER_INCENTIVE_OFFERS
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Offer.State.ELIGIBLE
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class CartsFirstOrderIncentiveChecker @Inject constructor(
    private val transactor: Transactor,
) {
    /** Returns true if the retailer has an eligible offer from the types in FIRST_ORDER_INCENTIVE_OFFERS. */
    fun hasEligibleOffer(retailerToken: Token<RETAILER>, now: DateTime): Boolean {
        return getRetailersWithEligibleOffers(setOf(retailerToken), now).contains(retailerToken)
    }

    fun getRetailersWithEligibleOffers(
        retailerTokens: Set<Token<RETAILER>>,
        now: DateTime,
    ): Set<Token<RETAILER>> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbOfferTable) { offers ->
                addIn(offers.cid.retailerToken, retailerTokens)
                addIn(offers.name, FIRST_ORDER_INCENTIVE_OFFERS)
                addEq(offers.state, ELIGIBLE)
                addOr(
                    YawnRestrictions.ge(offers.expireAt, now),
                    YawnRestrictions.isNull(offers.expireAt),
                )
                project(offers.cid.retailerToken)
            }.set()
        }
    }
}
