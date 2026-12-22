package com.faire.carts.producers

import com.faire.carts.v2.checkout_summary.producers.InsiderMembershipAndBenefitsData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Retailer
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INSIDER)
internal class CheckoutSummaryInsiderBenefitsByBrandProducerTest {
    private val producer = CheckoutSummaryInsiderBenefitsByBrandProducer()

    @Test
    fun `exposes the Insider benefits already fetched for the checkout summary`() {
        val insiderBenefitsByBrand = mapOf(Token.generate<BRAND>() to InsiderBrandBenefits())

        val result = producer.produce(
            InsiderMembershipAndBenefitsData(
                insiderBenefitsByBrand = insiderBenefitsByBrand,
                insiderMembershipState = Retailer.InsiderMembershipState.ACTIVE,
            ),
        )

        assertThat(result).isEqualTo(insiderBenefitsByBrand)
    }
}
