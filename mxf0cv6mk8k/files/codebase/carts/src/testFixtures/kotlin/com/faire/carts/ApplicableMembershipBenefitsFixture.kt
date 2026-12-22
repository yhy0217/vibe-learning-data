package com.faire.carts

import com.faire.core.money.moneyOf
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType
import com.faire.proto.data.FaireMoney

internal object ApplicableMembershipBenefitsFixture {
    fun create(
        benefits: List<ApplicableMembershipBenefitType> = listOf(ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING),
        discountPercentage: Int? = 0,
        minimumOrderAmount: FaireMoney? = moneyOf(100_00L, "USD"),
        openingOrderDiscountBps: Int? = 0,
        waivedMinimumOrderAmount: FaireMoney? = null,
    ): ApplicableMembershipBenefits {
        return ApplicableMembershipBenefits(
            benefits = benefits,
            discountPercentage = discountPercentage,
            minimumOrderAmount = minimumOrderAmount,
            openingOrderDiscountBps = openingOrderDiscountBps,
            waivedMinimumOrderAmount = waivedMinimumOrderAmount,
        )
    }
}
