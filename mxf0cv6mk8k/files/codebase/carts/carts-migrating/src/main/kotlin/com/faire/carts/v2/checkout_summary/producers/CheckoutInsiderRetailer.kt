package com.faire.carts.v2.checkout_summary.producers

import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitServiceRetailer
import com.faire.retailers.insider.LeanMembership

data class CheckoutInsiderRetailer(
    val benefitServiceRetailer: InsiderBenefitServiceRetailer,
    val insiderMemberships: List<LeanMembership>,
)
