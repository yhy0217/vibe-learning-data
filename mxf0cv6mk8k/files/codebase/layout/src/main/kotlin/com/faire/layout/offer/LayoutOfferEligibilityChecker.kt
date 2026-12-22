package com.faire.layout.offer

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.time.Clock
import com.faire.layout.persistence.DbOfferTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Offer
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutOfferEligibilityChecker @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
) {

    fun hasEligibleThresholdWaivingOffer(retailerToken: Token<RETAILER>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbOfferTable) { offer ->
                addEq(offer.retailerToken, retailerToken)
                addEq(offer.state, Offer.State.ELIGIBLE)
                addEq(offer.name, Offer.RetailerOfferName.INSIDER_THRESHOLD_WAIVING_FOR_NEW_RETAILERS)
                addOr(
                    YawnRestrictions.isNull(offer.expireAt),
                    YawnRestrictions.gt(offer.expireAt, clock.currentDateTime()),
                )
            }.exists()
        }
    }
}
