package com.faire.carts.producers

import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.AboveMaximum
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BelowMinimum
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BlockedExclusivity
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BrandInactive
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.BusinessUseBuyerRestricted
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.NeedsReview
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.NotApplicable
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.OnVacation
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.PlatformRestricted
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.RegionRestricted
import com.faire.carts.producers.qualifiers.IsFbfBenefitsRetailer
import com.faire.carts.producers.qualifiers.UserSessionCanPlaceOrder
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.BrandCartV2.ReviewStatus.NEEDS_REVIEW
import com.faire.proto.carts.BrandCartV2.State.ABOVE_MAXIMUM
import com.faire.proto.carts.BrandCartV2.State.BELOW_MINIMUM
import com.faire.proto.carts.BrandCartV2.State.BLOCKED_EXCLUSIVITY
import com.faire.proto.carts.BrandCartV2.State.ON_VACATION
import com.faire.proto.carts.BrandCartV2.State.PLATFORM_RESTRICTED
import com.faire.proto.carts.BrandCartV2.State.PLATFORM_RESTRICTED_BUSINESS_USE_BUYERS
import com.faire.proto.carts.BrandCartV2.State.REGION_RESTRICTED
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
@TagProductArea(ProductArea.CART)
internal class BrandCartCheckoutBlockedReasonProducer @Inject internal constructor() : Producer {
    @Produces
    fun produces(
        brandCarts: List<BrandCart>,
        cartBrands: Map<Token<BRAND>, CartBrand>,
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStats>,
        brandCartReviewsByBrandCartToken: Map<Token<BRAND_CART>, BrandCartV2.BrandCartReview>,
        @UserSessionCanPlaceOrder sessionCanPlaceOrder: Boolean,
        @IsFbfBenefitsRetailer isFaireSourceEligibleRetailer: Boolean,
    ): Map<Token<BRAND_CART>, CheckoutBlockedReason> {
        return brandCarts.associate { brandCart ->
            val brandCartToken = brandCart.token!!.toToken<BRAND_CART>()
            val brandToken = brandCart.brandToken!!.toToken<BRAND>()

            val brand = cartBrands.getValue(brandToken)
            val brandStats = brandStatsByBrandToken.getValue(brandToken)

            brandCartToken to computeCheckoutBlockedReason(
                brand = brand,
                brandCartStats = brandStats,
                reviewInfo = brandCartReviewsByBrandCartToken[brandCartToken],
                sessionCanPlaceOrder = sessionCanPlaceOrder,
                isFaireSourceBrand =
                brandCart.fulfilledByFaireBenefitsType == FULFILLED_BY_FAIRE_LAUNCH_BENEFITS,
                isFaireSourceRetailer = isFaireSourceEligibleRetailer,
            )
        }
    }

    private fun computeCheckoutBlockedReason(
        brand: CartBrand,
        brandCartStats: BrandStats,
        reviewInfo: BrandCartV2.BrandCartReview?,
        sessionCanPlaceOrder: Boolean,
        isFaireSourceBrand: Boolean,
        isFaireSourceRetailer: Boolean,
    ): CheckoutBlockedReason {
        val brandCartState = brandCartStats.brandState
        val brandVacationEndDate = brand.vacationEndDate
        val amountOverMaximum = brandCartStats.amountOverMaximum
        return when {
            !brand.isActive -> BrandInactive
            brandCartState == REGION_RESTRICTED -> RegionRestricted
            brandCartState == PLATFORM_RESTRICTED_BUSINESS_USE_BUYERS -> BusinessUseBuyerRestricted
            brandCartState == PLATFORM_RESTRICTED -> PlatformRestricted
            brandCartState == BLOCKED_EXCLUSIVITY -> BlockedExclusivity
            brandCartState == ON_VACATION && brandVacationEndDate != null -> {
                OnVacation(brandVacationEndDate)
            }
            brandCartState == ABOVE_MAXIMUM -> AboveMaximum(amountOverMaximum)
            brandCartState == BELOW_MINIMUM -> BelowMinimum(
                brandToken = brand.token,
                isFaireSourceBrand = isFaireSourceBrand,
                isFaireSourceRetailer = isFaireSourceRetailer,
            )
            !sessionCanPlaceOrder && reviewInfo?.status == NEEDS_REVIEW -> NeedsReview
            else -> NotApplicable
        }
    }

    sealed interface CheckoutBlockedReason {
        data object NotApplicable : CheckoutBlockedReason
        data object NeedsReview : CheckoutBlockedReason
        data object BrandInactive : CheckoutBlockedReason
        data object BlockedExclusivity : CheckoutBlockedReason
        data object RegionRestricted : CheckoutBlockedReason
        data object PlatformRestricted : CheckoutBlockedReason
        data object BusinessUseBuyerRestricted : CheckoutBlockedReason
        data class OnVacation(val vacationEndDate: DateTime) : CheckoutBlockedReason
        data class BelowMinimum(
            val brandToken: Token<BRAND>,
            val isFaireSourceBrand: Boolean,
            val isFaireSourceRetailer: Boolean,
        ) : CheckoutBlockedReason

        data class AboveMaximum(val amountOverMaximum: FaireMoney) : CheckoutBlockedReason
    }
}
