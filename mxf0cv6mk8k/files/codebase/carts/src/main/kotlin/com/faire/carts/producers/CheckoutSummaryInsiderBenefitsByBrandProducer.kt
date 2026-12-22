package com.faire.carts.producers

import com.faire.carts.v2.checkout_summary.producers.InsiderMembershipAndBenefitsData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import jakarta.inject.Inject
import jakarta.inject.Singleton

@RunOnRequestThread
@TagProductArea(ProductArea.INSIDER)
@Singleton
internal class CheckoutSummaryInsiderBenefitsByBrandProducer @Inject internal constructor() : Producer {
    @Produces
    fun produce(
        insiderMembershipAndBenefitsData: InsiderMembershipAndBenefitsData,
    ): Map<Token<BRAND>, InsiderBrandBenefits> = insiderMembershipAndBenefitsData.insiderBenefitsByBrand
}
