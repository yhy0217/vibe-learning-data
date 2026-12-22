package com.faire.carts.v2.checkout_summary.producers

import com.faire.carts.v2.checkout_summary.qualifiers.DdpWhitelistedByBrandToken
import com.faire.carts.v2.isInsiderShipping
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.withoutInsiderDutiesBenefits
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType
import com.faire.proto.data.ApplicableMembershipBenefits.ApplicableMembershipBenefitType.INSIDER_OPENING_ORDER_DISCOUNT
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import com.faire.proto.data.ShippingMethod
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitsFetcherBrand
import com.faire.retailers.insider.CoreInsiderMembershipStateService
import com.faire.retailers.insider.fromBrand
import com.faire.shipments.faireFundedGuaranteedShipping.FaireFundedGuaranteedShippingEligibilityChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.UPMARKET_PLUS)

private val INSIDER_SHIPPING_BENEFIT_TYPES = setOf(
    ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING,
    ApplicableMembershipBenefitType.INSIDER_FREE_SHIPPING_WITH_THRESHOLD,
    ApplicableMembershipBenefitType.INSIDER_FIRST_ORDER_WAIVED_THRESHOLD,
)

private val INSIDER_DUTIES_BENEFIT_TYPES = setOf(
    ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES,
    ApplicableMembershipBenefitType.INSIDER_FREE_DUTIES_WITH_THRESHOLD,
)

// Insider duties benefits are only ever granted alongside insider free shipping
// (see RetailersInsiderBenefitService.maybeAdd{Select,Threshold}FreeShippingAndDuties),
// so they are stripped together when flat-rate Faire-Funded Guaranteed Shipping displaces IFS.
private val INSIDER_SHIPPING_AND_DUTIES_BENEFIT_TYPES = INSIDER_SHIPPING_BENEFIT_TYPES + INSIDER_DUTIES_BENEFIT_TYPES

@TagProductArea(ProductArea.INSIDER)
@Singleton
class InsiderMembershipAndBenefitsDataProducer @Inject internal constructor(
    private val insiderBenefitService: CoreInsiderBenefitService,
    private val insiderMembershipStateService: CoreInsiderMembershipStateService,
    private val faireFundedGuaranteedShippingEligibilityChecker: FaireFundedGuaranteedShippingEligibilityChecker,
) : Producer {

    @Produces
    fun produce(
        checkoutInsiderRetailer: CheckoutInsiderRetailer,
        brands: Map<Token<BRAND>, Brand>,
        shippingMethod: ShippingMethod?,
        @DdpWhitelistedByBrandToken ddpWhitelistedByBrandToken: Map<Token<BRAND>, Boolean>,
    ): InsiderMembershipAndBenefitsData {
        val benefitServiceRetailer = checkoutInsiderRetailer.benefitServiceRetailer
        val retailerToken = benefitServiceRetailer.token
        val insiderBenefitsByBrand = insiderBenefitService.getBenefitsByBrandExtended(
            retailer = benefitServiceRetailer,
            brands = brands.values.map { InsiderBenefitsFetcherBrand.fromBrand(it) },
            considerEligibleAsActive = shippingMethod.isInsiderShipping(),
        )
        val insiderMembershipState = insiderMembershipStateService.getInsiderMembershipStateForRetailer(
            retailerToken = retailerToken,
            insiderMemberships = checkoutInsiderRetailer.insiderMemberships,
        )

        val sanitizedBenefitsByBrand = if (
            insiderMembershipState == Retailer.InsiderMembershipState.ACTIVE
            || shippingMethod.isInsiderShipping()
        ) {
            insiderBenefitsByBrand
        } else {
            insiderBenefitsByBrand.mapValues { (_, benefits) ->
                benefits.removeOpeningOrderDiscount()
            }
        }

        val flatRateBenefitsByBrand = if (
            faireFundedGuaranteedShippingEligibilityChecker
                .isRetailerOnFlatRateFaireFundedGuaranteedShipping(retailerToken)
        ) {
            sanitizedBenefitsByBrand.mapValues { (brandToken, benefits) ->
                benefits.removeInsiderShippingBenefits(
                    retailerToken = retailerToken,
                    brandToken = brandToken,
                    reason = "UPM+ Faire-Funded Guaranteed Shipping",
                )
            }
        } else {
            sanitizedBenefitsByBrand
        }

        val finalBenefitsByBrand = flatRateBenefitsByBrand.mapValues { (brandToken, benefits) ->
            if (ddpWhitelistedByBrandToken[brandToken] == true) {
                benefits.copy(
                    applicableMembershipBenefits = benefits.applicableMembershipBenefits?.withoutInsiderDutiesBenefits(),
                )
            } else {
                benefits
            }
        }

        return InsiderMembershipAndBenefitsData(
            insiderBenefitsByBrand = finalBenefitsByBrand,
            insiderMembershipState = insiderMembershipState,
        )
    }
}

private fun InsiderBrandBenefits.removeOpeningOrderDiscount(): InsiderBrandBenefits {
    val applicableBenefits = applicableMembershipBenefits ?: return this
    val hasOpeningOrderDiscount = applicableBenefits.openingOrderDiscountBps != null ||
        applicableBenefits.benefits.any { it == INSIDER_OPENING_ORDER_DISCOUNT }
    if (!hasOpeningOrderDiscount) return this

    val sanitizedApplicableBenefits = applicableBenefits.copy(
        benefits = applicableBenefits.benefits.filterNot { it == INSIDER_OPENING_ORDER_DISCOUNT },
        openingOrderDiscountBps = null,
    )

    return copy(applicableMembershipBenefits = sanitizedApplicableBenefits)
}

/**
 * Removes insider free-shipping signals (`detailedFreeShippingReason` and insider shipping benefit types,
 * including coupled duties and opening-order-discount benefits) so side cart / checkout UI stop showing
 * shipping badges and messages when the brand's shipping/duties are covered by some other program (e.g.
 * flat-rate Faire-Funded Guaranteed Shipping, or DDP whitelisting). `INSIDER_OPENING_ORDER_DISCOUNT` is only
 * stripped when paired with insider shipping; when it is the sole benefit it is preserved. Other discount
 * benefits (e.g. `INSIDER_DISCOUNT_BPS`) are always preserved.
 */
private fun InsiderBrandBenefits.removeInsiderShippingBenefits(
    retailerToken: Token<RETAILER>,
    brandToken: Token<BRAND>,
    reason: String,
): InsiderBrandBenefits {
    val applicableWithoutInsiderShipping = applicableMembershipBenefits?.removeInsiderShippingBenefitTypes()
    val hasChange = detailedFreeShippingReason != null ||
        applicableWithoutInsiderShipping != applicableMembershipBenefits
    if (!hasChange) return this
    logger.info {
        "Skipping insider shipping benefits for $reason: retailer=$retailerToken, brand=$brandToken"
    }
    return copy(
        detailedFreeShippingReason = null,
        applicableMembershipBenefits = applicableWithoutInsiderShipping,
    )
}

private fun ApplicableMembershipBenefits.removeInsiderShippingBenefitTypes(): ApplicableMembershipBenefits {
    val hasInsiderShippingOrDuties = benefits.any { it in INSIDER_SHIPPING_AND_DUTIES_BENEFIT_TYPES }
    if (!hasInsiderShippingOrDuties) return this
    return copy(
        benefits = benefits.filterNot {
            it in INSIDER_SHIPPING_AND_DUTIES_BENEFIT_TYPES || it == INSIDER_OPENING_ORDER_DISCOUNT
        },
        minimumOrderAmount = null,
        waivedMinimumOrderAmount = null,
        openingOrderDiscountBps = null,
    )
}
