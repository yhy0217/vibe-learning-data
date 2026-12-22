package com.faire.carts.v2

import com.faire.carts.ApplicableMembershipBenefitsFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_DISCOUNT_BPS
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_OPENING_ORDER_DISCOUNT
import com.faire.proto.data.FaireMoney
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.CART)
internal class InsiderBenefitsAggregatorTest {

    @Test
    fun `empty input returns null`() {
        assertThat(InsiderBenefitsAggregator.resolveFaireSourceSharedBenefits(listOf())).isNull()
    }

    @Test
    fun `single brand passes its benefits through`() {
        val benefits = benefits(
            benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_DISCOUNT_BPS),
            discountPercentage = 10,
        )

        assertThat(InsiderBenefitsAggregator.resolveFaireSourceSharedBenefits(listOf(benefits))).isEqualTo(benefits)
    }

    @Test
    fun `identical benefits across brands are passed through verbatim`() {
        val brand = benefits(
            benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_DISCOUNT_BPS, INSIDER_OPENING_ORDER_DISCOUNT),
            discountPercentage = 15,
            openingOrderDiscountBps = 500,
        )

        assertThat(InsiderBenefitsAggregator.resolveFaireSourceSharedBenefits(listOf(brand, brand, brand))).isEqualTo(brand)
    }

    @Test
    fun `brands differing on benefit types return the intersection with numerics dropped`() {
        val brandA = benefits(
            benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_DISCOUNT_BPS),
            discountPercentage = 10,
        )
        val brandB = benefits(benefits = listOf(INSIDER_FREE_SHIPPING))

        val result = InsiderBenefitsAggregator.resolveFaireSourceSharedBenefits(listOf(brandA, brandB))

        assertThat(result).isEqualTo(benefits(benefits = listOf(INSIDER_FREE_SHIPPING)))
    }

    @Test
    fun `no shared benefit types returns null`() {
        val brandA = benefits(benefits = listOf(INSIDER_FREE_SHIPPING))
        val brandB = benefits(benefits = listOf(INSIDER_DISCOUNT_BPS), discountPercentage = 10)

        assertThat(InsiderBenefitsAggregator.resolveFaireSourceSharedBenefits(listOf(brandA, brandB))).isNull()
    }

    @Test
    fun `brands sharing a discount keep it even when they differ on other benefit types`() {
        val brandA = benefits(
            benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_DISCOUNT_BPS, INSIDER_OPENING_ORDER_DISCOUNT),
            discountPercentage = 10,
            openingOrderDiscountBps = 500,
        )
        val brandB = benefits(
            benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_DISCOUNT_BPS),
            discountPercentage = 10,
        )

        val result = InsiderBenefitsAggregator.resolveFaireSourceSharedBenefits(listOf(brandA, brandB))

        assertThat(result).isEqualTo(
            benefits(
                benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_DISCOUNT_BPS),
                discountPercentage = 10,
            ),
        )
    }

    @Test
    fun `brands disagreeing on discountPercentage drop the field`() {
        val brandA = benefits(
            benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_DISCOUNT_BPS),
            discountPercentage = 10,
        )
        val brandB = benefits(
            benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_DISCOUNT_BPS),
            discountPercentage = 20,
        )

        val result = InsiderBenefitsAggregator.resolveFaireSourceSharedBenefits(listOf(brandA, brandB))

        assertThat(result).isEqualTo(
            benefits(benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_DISCOUNT_BPS)),
        )
    }

    @Test
    fun `brands disagreeing on openingOrderDiscountBps drop the field`() {
        val brandA = benefits(
            benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_OPENING_ORDER_DISCOUNT),
            openingOrderDiscountBps = 500,
        )
        val brandB = benefits(
            benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_OPENING_ORDER_DISCOUNT),
            openingOrderDiscountBps = 1000,
        )

        val result = InsiderBenefitsAggregator.resolveFaireSourceSharedBenefits(listOf(brandA, brandB))

        assertThat(result).isEqualTo(
            benefits(benefits = listOf(INSIDER_FREE_SHIPPING, INSIDER_OPENING_ORDER_DISCOUNT)),
        )
    }

    @ParameterizedTest
    @EnumSource(
        value = ApplicableMembershipBenefitType::class,
        names = [
            "INSIDER_FREE_SHIPPING_WITH_THRESHOLD",
            "INSIDER_FREE_DUTIES_WITH_THRESHOLD",
            "INSIDER_FREE_DUTIES",
            "INSIDER_FIRST_ORDER_WAIVED_THRESHOLD",
        ],
    )
    fun `any brand with an unsupported benefit returns null`(unsupported: ApplicableMembershipBenefitType) {
        val brandA = benefits(benefits = listOf(INSIDER_FREE_SHIPPING))
        val brandB = benefits(benefits = listOf(INSIDER_FREE_SHIPPING, unsupported))

        assertThat(InsiderBenefitsAggregator.resolveFaireSourceSharedBenefits(listOf(brandA, brandB))).isNull()
    }
}

/**
 * Tight-defaults variant of [ApplicableMembershipBenefitsFixture.create] — all numeric fields
 * default to null so each test only has to state the fields it cares about.
 */
private fun benefits(
    benefits: List<ApplicableMembershipBenefitType>,
    discountPercentage: Int? = null,
    minimumOrderAmount: FaireMoney? = null,
    openingOrderDiscountBps: Int? = null,
    waivedMinimumOrderAmount: FaireMoney? = null,
): ApplicableMembershipBenefits = ApplicableMembershipBenefitsFixture.create(
    benefits = benefits,
    discountPercentage = discountPercentage,
    minimumOrderAmount = minimumOrderAmount,
    openingOrderDiscountBps = openingOrderDiscountBps,
    waivedMinimumOrderAmount = waivedMinimumOrderAmount,
)
