package com.faire.categories

import com.faire.category.navigation.FaireSourceRetailerEligibilityDataLoader
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutFaireSourceRetailerEligibilityDataLoader @Inject constructor(
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
) : FaireSourceRetailerEligibilityDataLoader {
    override fun isFaireSourceEligibleRetailer(retailerToken: Token<RETAILER>): Boolean =
        faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(retailerToken)
}
