package com.faire.layout.retailers.offers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.money.moneyOf
import com.faire.layout.persistence.DbOfferTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Offer
import com.faire.retailers.offers.opening_order_discount.OpeningOrderDiscountEligibilityProvider
import com.faire.retailers.offers.opening_order_discount.OpeningOrderDiscountEligibilityProvider.OpeningOrderDiscountEligibilityData
import jakarta.inject.Inject

internal class LayoutOpeningOrderDiscountEligibilityProviderDataLoader @Inject constructor(
    private val transactor: Transactor,
) : OpeningOrderDiscountEligibilityProvider.DataLoader {
    override fun getLastOpeningOrderDiscountOffer(
        retailerToken: Token<RETAILER>,
    ): OpeningOrderDiscountEligibilityData? {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbOfferTable) { row ->
                addEq(row.retailerToken, retailerToken)
                addEq(row.name, Offer.RetailerOfferName.OPENING_ORDER_DISCOUNT)
            }.maxBy { expireAt }
                ?.let { dbOffer ->
                    OpeningOrderDiscountEligibilityData(
                        expireAt = dbOffer.expireAt,
                        state = dbOffer.state,
                        discountBps = dbOffer.discountBps,
                        discountBpsCapAmount = dbOffer.discountBpsCapMinor?.let { moneyOf(it, dbOffer.currency) },
                        // For now layout service does not need this field. If it does one day then
                        // we need to replicate it from backend
                        recurring = null,
                    )
                }
        }
    }
}
