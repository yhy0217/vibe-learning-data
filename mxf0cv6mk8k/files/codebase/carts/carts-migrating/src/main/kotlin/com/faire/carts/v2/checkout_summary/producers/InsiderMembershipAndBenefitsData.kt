package com.faire.carts.v2.checkout_summary.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.data.Retailer
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits

data class InsiderMembershipAndBenefitsData(
    val insiderBenefitsByBrand: Map<Token<BRAND>, InsiderBrandBenefits>,
    val insiderMembershipState: Retailer.InsiderMembershipState,
)
