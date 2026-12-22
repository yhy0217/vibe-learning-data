package com.faire.retailers.offers.waived_threshold

import com.faire.carts.persistence.DbOfferTable
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Offer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.INSIDER)
@Singleton
internal class WaivedThresholdOfferChecker @Inject constructor(
    private val transactor: Transactor,
) {
    fun hasOffer(retailerToken: Token<TokenType.RETAILER>): Boolean {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbOfferTable) { offer ->
                addEq(offer.cid.retailerToken, retailerToken)
                addEq(offer.state, Offer.State.ELIGIBLE)
                addEq(offer.name, Offer.RetailerOfferName.INSIDER_THRESHOLD_WAIVING_FOR_NEW_RETAILERS)
            }.uniqueResult() != null
        }
    }
}
