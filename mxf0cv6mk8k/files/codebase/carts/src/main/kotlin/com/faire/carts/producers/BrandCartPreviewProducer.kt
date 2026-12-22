package com.faire.carts.producers

import com.faire.brand.promos.CartPromoStatus
import com.faire.brand.promos.CartPromoTextBuilder
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason
import com.faire.carts.producers.BrandCartCheckoutBlockedReasonProducer.CheckoutBlockedReason.NotApplicable
import com.faire.carts.producers.qualifiers.IsFbfBenefitsRetailer
import com.faire.carts.producers.qualifiers.IsOnSaleCartPrioritizationEnabled
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.coerceAtLeast
import com.faire.fbf.faire_source.FaireSourceLabelProvider
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCartPreview
import com.faire.proto.carts.BrandCartPreview.Tooltip
import com.faire.proto.carts.BrandCartPromoStatusEnum
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.ShipmentGroup
import com.faire.proto.data.FulfilledByFaireBenefitsType
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class BrandCartPreviewProducer @Inject constructor(
    private val cartPromoTextBuilder: CartPromoTextBuilder,
) : Producer {
    @Produces
    fun produces(
        brandCarts: List<BrandCartV2>,
        cartBrands: Map<Token<BRAND>, CartBrand>,
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStats>,
        minimumFieldsByBrandToken: Map<Token<BRAND>, BrandCartMinimumFields>,
        shipmentGroupsByBrandToken: Map<Token<BRAND>, List<ShipmentGroup>>,
        discountedTotalsByBrand: Map<Token<BRAND>, BrandCartPreviewDiscountedTotals>,
        cartItemsV2: List<CartItemV2>,
        checkoutTooltipByBrandCartToken: Map<Token<BRAND_CART>, Tooltip>,
        checkoutBlockedReasonByBrandCartToken: Map<Token<BRAND_CART>, CheckoutBlockedReason>,
        insiderMessagingByBrand: Map<Token<BRAND>, InsiderMessagingData>,
        promoDescriptionsByBrandToken: Map<Token<BRAND>, String>,
        promoStatusByBrandToken: Map<Token<BRAND>, CartPromoStatus>,
        @IsOnSaleCartPrioritizationEnabled isOnSaleCartPrioritizationEnabled: Boolean,
        @IsFbfBenefitsRetailer isFaireSourceEligibleRetailer: Boolean,
    ): List<BrandCartPreview> {
        val cartItemsV2ByBrandToken = cartItemsV2.groupBy { it.brandToken!!.toToken<BRAND>() }

        return brandCarts.map { brandCart ->
            val brandCartToken = brandCart.token!!.toToken<BRAND_CART>()
            val brandToken = brandCart.brandToken!!.toToken<BRAND>()

            val brand = cartBrands.getValue(brandToken)
            val brandStats = brandStatsByBrandToken.getValue(brandToken)
            val minimumFields = minimumFieldsByBrandToken.getValue(brandToken)
            val brandCartItems = cartItemsV2ByBrandToken.getValue(brandToken)

            val faireSourceLabel = if (
                brandCart.fulfilledByFaireBenefitsType == FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS &&
                isFaireSourceEligibleRetailer
            ) {
                FaireSourceLabelProvider.generateFaireSourceLabel()
            } else {
                null
            }

            val discountedTotals = discountedTotalsByBrand.getValue(brandToken)
            val total = discountedTotals.totalAfterAllBrandPromos
            val originalTotal = if (discountedTotals.originalItemTotal != total) {
                discountedTotals.originalItemTotal
            } else {
                null
            }
            val featuredShipmentLabel = minimumFields.featuredShipmentGroupIdentifier
                ?.takeUnless { brandStats.hasEveryShipmentAboveMinimum() }
                ?.let { identifier ->
                    shipmentGroupsByBrandToken[brandToken]
                        ?.firstOrNull { it.identifier == identifier }
                        ?.orderLabelFormatted
                }

            val promoStatus = promoStatusByBrandToken[brandToken]
            val brandPromotionDescription = cartPromoTextBuilder.tileDescription(
                promoStatus = promoStatus.takeIf { isOnSaleCartPrioritizationEnabled },
                rawPromoDescription = promoDescriptionsByBrandToken[brandToken],
            )

            BrandCartPreview(
                brandToken = brand.token.id,
                brandName = brand.name,
                profileImage = brand.profileImage,
                total = total,
                totalBeforeDiscounts = originalTotal,
                amountBelowMinimum = minimumFields.amountBelowMinimum.coerceAtLeast(0),
                minimumOrderAmount = brandStats.minimumAmount,
                checkoutTooltip = checkoutTooltipByBrandCartToken[brandCartToken],
                insiderBenefits = insiderMessagingByBrand[brandToken]?.insiderBenefits,
                insiderLabel = insiderMessagingByBrand[brandToken]?.redesignedInsiderLabel,
                faireSourceBadge = faireSourceLabel,
                fbfBenefitsType = brandCart.fulfilledByFaireBenefitsType,
                cartItemCount = brandCartItems.size.toLong(),
                cartItemImages = brandCartItems.mapNotNull { it.image }.take(5),
                brandPromotionDescription = brandPromotionDescription,
                disableCheckoutButton = checkoutBlockedReasonByBrandCartToken[brandCartToken]?.let { it != NotApplicable } ?: false,
                savedForLater = brandCart.savedForLater,
                featuredShipmentLabel = featuredShipmentLabel,
                promoStatus = promoStatus?.status?.toProto() ?: BrandCartPromoStatusEnum.PromoStatus.NONE,
            )
        }
    }
}
