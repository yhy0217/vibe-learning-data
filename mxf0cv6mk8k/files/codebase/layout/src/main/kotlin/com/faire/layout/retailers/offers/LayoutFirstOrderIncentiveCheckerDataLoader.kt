package com.faire.layout.retailers.offers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.protos.RetailerOfferNames.FIRST_ORDER_INCENTIVE_OFFERS
import com.faire.layout.persistence.DbOffer
import com.faire.layout.persistence.DbOfferTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.FirstOrderIncentiveDiscountData
import com.faire.proto.data.Offer.State.ELIGIBLE
import com.faire.retailers.offers.first_order_incentive.FirstOrderIncentiveChecker
import com.faire.retailers.offers.first_order_incentive.FirstOrderIncentiveDiscountDataMapper
import com.faire.retailers.offers.first_order_incentive.FirstOrderIncentiveOfferSelection
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutFirstOrderIncentiveCheckerDataLoader @Inject constructor(
    private val transactor: Transactor,
) : FirstOrderIncentiveChecker.DataLoader {
    override fun getLatestEligibleFirstOrderIncentiveData(
        retailerToken: Token<RETAILER>,
    ): FirstOrderIncentiveDiscountData? {
        return transactor.callReplicaReadOnly { session ->
            val offers = session.createYawnCriteria(DbOfferTable) { row ->
                addEq(row.retailerToken, retailerToken)
                addIn(row.name, FIRST_ORDER_INCENTIVE_OFFERS)
                addEq(row.state, ELIGIBLE)
            }.list()
            FirstOrderIncentiveOfferSelection.selectLatest(offers.map { it.toFirstOrderIncentiveDiscountData() })
        }
    }
}

private fun DbOffer.toFirstOrderIncentiveDiscountData(): FirstOrderIncentiveDiscountData {
    return FirstOrderIncentiveDiscountDataMapper.fromOfferFields(
        offerName = name,
        expireAt = expireAt,
        discountBps = discountBps,
        excludedBrands = excludedBrands,
        discountBpsCapMinor = discountBpsCapMinor,
        currency = currency,
        source = null,
    )
}
