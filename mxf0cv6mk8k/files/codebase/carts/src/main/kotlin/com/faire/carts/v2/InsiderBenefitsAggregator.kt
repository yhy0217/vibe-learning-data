package com.faire.carts.v2

import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_DISCOUNT_BPS
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FIRST_ORDER_WAIVED_THRESHOLD
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES_WITH_THRESHOLD
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING_WITH_THRESHOLD
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_OPENING_ORDER_DISCOUNT

private val UNSUPPORTED_BENEFIT_TYPES = setOf(
    INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
    INSIDER_FREE_DUTIES_WITH_THRESHOLD,
    INSIDER_FIRST_ORDER_WAIVED_THRESHOLD,
    INSIDER_FREE_DUTIES,
)

/**
 * Resolves a Faire Source-safe aggregate of per-brand [ApplicableMembershipBenefits].
 *
 * Returns `null` when input is empty, shared benefits are empty, or any brand has an unsupported
 * benefit (threshold variants / free duties).
 *
 * Otherwise returns:
 *  - `benefits`: intersection across brands;
 *  - `discountPercentage` and `openingOrderDiscountBps`: only when gated by a shared benefit enum
 *    and identical across all brands.
 */
internal object InsiderBenefitsAggregator {
    fun resolveFaireSourceSharedBenefits(
        applicableBenefitsByBrand: List<ApplicableMembershipBenefits>,
    ): ApplicableMembershipBenefits? {
        if (applicableBenefitsByBrand.isEmpty()) return null
        if (applicableBenefitsByBrand.any { it.hasUnsupportedBenefit() }) return null

        val shared = applicableBenefitsByBrand.first().benefits.distinct().filter { benefit ->
            applicableBenefitsByBrand.all { benefit in it.benefits }
        }
        if (shared.isEmpty()) return null

        return ApplicableMembershipBenefits(
            benefits = shared,
            discountPercentage = applicableBenefitsByBrand.sharedValue(
                selector = { it.discountPercentage },
                gatedOn = INSIDER_DISCOUNT_BPS in shared,
            ),
            openingOrderDiscountBps = applicableBenefitsByBrand.sharedValue(
                selector = { it.openingOrderDiscountBps },
                gatedOn = INSIDER_OPENING_ORDER_DISCOUNT in shared,
            ),
        )
    }

    private fun ApplicableMembershipBenefits.hasUnsupportedBenefit(): Boolean =
        benefits.any { it in UNSUPPORTED_BENEFIT_TYPES }

    /** The single value shared (non-null and identical) by every brand when gated; otherwise null. */
    private fun <T : Any> List<ApplicableMembershipBenefits>.sharedValue(
        selector: (ApplicableMembershipBenefits) -> T?,
        gatedOn: Boolean,
    ): T? = if (gatedOn) map(selector).distinct().singleOrNull() else null
}
