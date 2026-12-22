package com.faire.retailers.offers.first_order_incentive_discount

import com.faire.carts.persistence.DbOfferTable
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.money.moneyOf
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Offer.RetailerOfferName.OPENING_ORDER_DISCOUNT
import com.faire.retailers.offers.opening_order_discount.OpeningOrderDiscountEligibilityProvider
import com.faire.retailers.offers.opening_order_discount.OpeningOrderDiscountEligibilityProvider.OpeningOrderDiscountEligibilityData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsOpeningOrderDiscountEligibilityProviderDataLoader @Inject constructor(
    private val transactor: Transactor,
) : OpeningOrderDiscountEligibilityProvider.DataLoader {
    override fun getLastOpeningOrderDiscountOffer(
        retailerToken: Token<RETAILER>,
    ): OpeningOrderDiscountEligibilityData? {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbOfferTable) { offer ->
                addEq(offer.cid.retailerToken, retailerToken)
                addEq(offer.name, OPENING_ORDER_DISCOUNT)
            }
                .maxBy { expireAt }
                ?.let { dbOffer ->
                    OpeningOrderDiscountEligibilityData(
                        expireAt = dbOffer.expireAt,
                        state = dbOffer.state,
                        discountBps = dbOffer.discountBps,
                        discountBpsCapAmount = dbOffer.discountBpsCapMinor?.let { moneyOf(it, dbOffer.currency) },
                        // For now carts service does not need this field. If it does one day then
                        // we need to replicate it from backend
                        recurring = null,
                    )
                }
        }
    }
}
