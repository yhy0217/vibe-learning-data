package com.faire.carts.producers

import com.faire.carts.ApplicableMembershipBenefitsFixture
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_DISCOUNT_BPS
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES_WITH_THRESHOLD
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING_WITH_THRESHOLD
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class DdpAdjustedApplicableBenefitsByBrandProducerTest {
    private val producer = DdpAdjustedApplicableBenefitsByBrandProducer()

    @Test
    fun `strips only insider duties benefits for DDP whitelisted brands`() {
        val brandToken = Token.generate<BRAND>()
        val benefits = ApplicableMembershipBenefitsFixture.create(
            benefits = listOf(
                INSIDER_FREE_SHIPPING,
                INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
                INSIDER_FREE_DUTIES,
                INSIDER_FREE_DUTIES_WITH_THRESHOLD,
                INSIDER_DISCOUNT_BPS,
            ),
        )

        val result = producer.produces(
            applicableBenefitsByBrand = mapOf(brandToken to benefits),
            ddpWhitelistedByBrandToken = mapOf(brandToken to true),
        )

        assertThat(result.getValue(brandToken)).isEqualTo(
            benefits.copy(
                benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_FREE_SHIPPING_WITH_THRESHOLD, INSIDER_DISCOUNT_BPS),
            ),
        )
    }

    @Test
    fun `leaves benefits unchanged for brands that are not DDP whitelisted`() {
        val brandToken = Token.generate<BRAND>()
        val benefits = ApplicableMembershipBenefitsFixture.create(
            benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_DISCOUNT_BPS),
        )

        val result = producer.produces(
            applicableBenefitsByBrand = mapOf(brandToken to benefits),
            ddpWhitelistedByBrandToken = mapOf(brandToken to false),
        )

        assertThat(result.getValue(brandToken)).isEqualTo(benefits)
    }

    @Test
    fun `leaves benefits unchanged for brands missing from the DDP whitelist map`() {
        val brandToken = Token.generate<BRAND>()
        val benefits = ApplicableMembershipBenefitsFixture.create(
            benefits = listOf(INSIDER_FREE_SHIPPING),
        )

        val result = producer.produces(
            applicableBenefitsByBrand = mapOf(brandToken to benefits),
            ddpWhitelistedByBrandToken = mapOf(),
        )

        assertThat(result.getValue(brandToken)).isEqualTo(benefits)
    }
}
