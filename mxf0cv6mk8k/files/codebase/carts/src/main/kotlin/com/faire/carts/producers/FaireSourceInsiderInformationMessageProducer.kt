package com.faire.carts.producers

import com.faire.carts.producers.qualifiers.DdpAdjustedApplicableBenefitsByBrand
import com.faire.carts.producers.qualifiers.HasInsiderWaivedThresholdOffer
import com.faire.carts.producers.qualifiers.IsEligibleForInsiderTracking
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.FaireSourceInsiderMessaging
import com.faire.carts.v2.InsiderInformationMessageGenerator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.sumOrZeroOf
import com.faire.core.session.CurrentUser
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InsiderLabel
import com.faire.proto.data.Retailer
import com.faire.retailers.free_shipping.FreeShippingChecker
import com.faire.shipments.BrandCartAmounts
import com.faire.shipments.BrandOrderFreeShippingReasons
import com.faire.shipments.FreeShippingService
import com.faire.shipments.faireFundedGuaranteedShipping.FaireFundedGuaranteedShippingEligibilityChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

/**
 * Produces the Insider messaging for the combined Faire Source selection: the upsell
 * [InformationMessage] and the [InsiderLabel] derived from it.
 *
 * The upsell message is built from benefits shared across all selected brands and is suppressed
 * for retailers eligible for Insider tracking (active members), mirroring brand cart behaviour in
 * [AugmentedBrandCartV2Producer].
 */
@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class FaireSourceInsiderInformationMessageProducer @Inject constructor(
    private val insiderInformationMessageGenerator: InsiderInformationMessageGenerator,
    private val freeShippingChecker: FreeShippingChecker,
    private val faireSourceMinimumOrderAmountResolver: FaireSourceMinimumOrderAmountResolver,
    private val faireFundedGuaranteedShippingEligibilityChecker: FaireFundedGuaranteedShippingEligibilityChecker,
    private val freeShippingService: FreeShippingService,
) : Producer {

    @Produces
    fun produce(
        cartRetailer: CartRetailer,
        retailer: Retailer,
        brands: Map<Token<BRAND>, CartBrand>,
        brandStats: Map<Token<BRAND>, BrandStats>,
        @CurrentUser currencyUnit: CurrencyUnit,
        @HasInsiderWaivedThresholdOffer hasInsiderWaivedThresholdOffer: Boolean,
        @IsEligibleForInsiderTracking isEligibleForInsiderTracking: Boolean,
        @DdpAdjustedApplicableBenefitsByBrand ddpAdjustedBenefitsByBrand: Map<Token<BRAND>, ApplicableMembershipBenefits>,
    ): FaireSourceInsiderMessaging {
        if (
            faireFundedGuaranteedShippingEligibilityChecker
                .isRetailerOnFlatRateFaireFundedGuaranteedShipping(cartRetailer.token)
        ) {
            return FaireSourceInsiderMessaging(insiderInformationMessage = null, insiderLabel = null)
        }

        val message = buildAggregatedMessage(
            cartRetailer = cartRetailer,
            brands = brands,
            applicableBenefitsByBrand = ddpAdjustedBenefitsByBrand,
            brandStats = brandStats,
            currencyUnit = currencyUnit,
            hasInsiderWaivedThresholdOffer = hasInsiderWaivedThresholdOffer,
        )
        val suppressUpsell = isEligibleForInsiderTracking ||
            (
                message != null &&
                    allBrandsAlreadyHaveNonInsiderFreeShipping(retailer, brands, brandStats)
                )
        return FaireSourceInsiderMessaging(
            insiderInformationMessage = if (suppressUpsell) null else message,
            insiderLabel = message?.label?.let {
                InsiderLabel(text = it, hasWaivedThreshold = message.hasWaivedThreshold)
            },
        )
    }

    private fun allBrandsAlreadyHaveNonInsiderFreeShipping(
        retailer: Retailer,
        brands: Map<Token<BRAND>, CartBrand>,
        brandStats: Map<Token<BRAND>, BrandStats>,
    ): Boolean {
        if (brands.isEmpty()) return false

        val brandCartAmounts = brands.mapNotNull { (brandToken, cartBrand) ->
            val cartAmount = brandStats[brandToken]?.itemTotal ?: return@mapNotNull null
            cartBrand.toBrandProto() to BrandCartAmounts(
                cartAmount = cartAmount,
                cartAmountAfterBrandLevelDiscounts = cartAmount,
            )
        }.toMap()
        if (brandCartAmounts.size != brands.size) return false

        val reasonsByBrand = freeShippingService.getBulkFreeShippingReasonsForAmounts(retailer, brandCartAmounts)

        return brands.keys.all { brandToken ->
            val reason = reasonsByBrand[brandToken]?.freeShippingReason
            reason != null && reason !in BrandOrderFreeShippingReasons.INSIDER_FREE_SHIPPING_REASONS
        }
    }

    private fun buildAggregatedMessage(
        cartRetailer: CartRetailer,
        brands: Map<Token<BRAND>, CartBrand>,
        applicableBenefitsByBrand: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        brandStats: Map<Token<BRAND>, BrandStats>,
        currencyUnit: CurrencyUnit,
        hasInsiderWaivedThresholdOffer: Boolean,
    ): InformationMessage? {
        if (brands.isEmpty()) return null
        // All selected brands must have benefits resolved; otherwise the message would be derived from a subset.
        if (applicableBenefitsByBrand.size != brands.size) return null

        val brandDirectFreeShipping = freeShippingChecker.hasFaireDirectFreeShippingForBrands(
            retailer = cartRetailer.toPromoCodeRetailer(),
            brandTokens = brands.keys,
        )

        val aggregateTotal = brandStats.values.map { it.itemTotal }.sumOrZeroOf(currencyUnit)
        val faireSourceMinimumOrderAmount = faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(currencyUnit)

        return insiderInformationMessageGenerator.buildAggregatedCartInformationMessage(
            retailer = cartRetailer,
            applicableBenefitsByBrand = applicableBenefitsByBrand,
            brandDirectFreeShipping = brandDirectFreeShipping,
            aggregateTotal = aggregateTotal,
            faireSourceMinimumOrderAmount = faireSourceMinimumOrderAmount,
            currencyUnit = currencyUnit,
            hasInsiderWaivedThresholdOffer = hasInsiderWaivedThresholdOffer,
        )
    }
}
