package com.faire.carts.producers

import com.faire.carts.producers.qualifiers.DdpAdjustedApplicableBenefitsByBrand
import com.faire.carts.producers.qualifiers.HasInsiderWaivedThresholdOffer
import com.faire.carts.producers.qualifiers.IsEligibleForInsiderTracking
import com.faire.carts.producers.qualifiers.IsFbfBenefitsRetailer
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartBrand
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.InsiderInformationMessageGenerator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.session.CurrentUser
import com.faire.money.MoneyChanger
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingReason
import com.faire.proto.data.FreeShippingStatusResponse.FreeShippingStatus
import com.faire.proto.data.FulfilledByFaireBenefitsType.FULFILLED_BY_FAIRE_LAUNCH_BENEFITS
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InsiderLabel
import com.faire.shipments.cost.ShippingCostExplainer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import org.joda.money.CurrencyUnit

@Singleton
internal class InsiderInformationMessageProducer @Inject constructor(
    private val moneyChanger: MoneyChanger,
    private val shippingCostExplainerProvider: ActionScoped<ShippingCostExplainer>,
    private val insiderInformationMessageGenerator: InsiderInformationMessageGenerator,
) : Producer {
    @Produces
    fun produces(
        brandCartsV2: List<BrandCartV2>,
        retailer: CartRetailer,
        cartBrands: Map<Token<BRAND>, CartBrand>,
        brandPromoCollectionsByBrandToken: Map<Token<BRAND>, List<BrandPromoCollection>>,
        freeShippingStatusesByBrand: Map<Token<BRAND>, List<FreeShippingStatus>>,
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStats>,
        @CurrentUser currencyUnit: CurrencyUnit,
        @IsEligibleForInsiderTracking isEligibleForInsiderTracking: Boolean,
        @HasInsiderWaivedThresholdOffer hasInsiderWaivedThresholdOffer: Boolean,
        @IsFbfBenefitsRetailer isFaireSourceEligibleRetailer: Boolean,
        insiderFreeShippingReasons: Map<Token<BRAND>, FreeShippingReason>,
        @DdpAdjustedApplicableBenefitsByBrand ddpAdjustedBenefitsByBrand: Map<Token<BRAND>, ApplicableMembershipBenefits>,
    ): Map<Token<BRAND>, InsiderMessagingData> {
        val brandInsiderProgress = BrandInsiderProgressResolver.resolve(
            brandCartsV2 = brandCartsV2,
            brandStatsByBrandToken = brandStatsByBrandToken,
            currencyUnit = currencyUnit,
            convertPromoValue = { moneyChanger.convert(it, currencyUnit) },
        )
        val brandTotalsAfterDiscounts = brandInsiderProgress.totalsByBrand
        val brandsWithStaticInsiderThreshold = brandInsiderProgress.brandsWithStaticThreshold

        val insiderBrands = cartBrands.values.map { it.toInsiderBenefitsFetcherBrand() }

        val shippingCostExplanation = shippingCostExplainerProvider.get().getExplanation()
        val brandsWithGuaranteedFreeShipping = shippingCostExplanation.shipmentExplanations
            .asSequence()
            .filter { it.guaranteedShippingExplanation?.freeShippingExplanation != null }
            .mapToSet { it.brandToken }

        val brandsWithBrandPromoFreeShipping = brandCartsV2.mapNotNullToSet { brandCartV2 ->
            val brandToken = brandCartV2.brandToken!!.toToken<BRAND>()
            if (brandCartV2.brandPromos.any { it.freeShipping == true }) brandToken else null
        }

        val brandsWithBrandPromoCollectionFreeShipping =
            brandPromoCollectionsByBrandToken.entries.mapNotNullToSet { (brandToken, collections) ->
                if (collections.any { collection -> collection.promos.any { it.freeShipping == true } }) {
                    brandToken
                } else {
                    null
                }
            }

        val applicableBrands = insiderBrands
            .filter { brand ->
                val hasBrandFundedFreeShipping = brand.token.id in brandsWithGuaranteedFreeShipping ||
                    brand.token in brandsWithBrandPromoFreeShipping ||
                    brand.token in brandsWithBrandPromoCollectionFreeShipping
                val insiderWinsFreeShipping = brand.token in insiderFreeShippingReasons
                insiderWinsFreeShipping || !hasBrandFundedFreeShipping
            }
            .toList()

        val applicableBrandTokens = applicableBrands.map { it.token }

        val applicableBenefitsByBrand = ddpAdjustedBenefitsByBrand.filter { it.key in applicableBrandTokens }

        return if (isEligibleForInsiderTracking) {
            buildRedesignedCartMessaging(
                retailer = retailer,
                brandCartsV2 = brandCartsV2,
                applicableBenefitsByBrand = applicableBenefitsByBrand,
                brandTotalsAfterDiscounts = brandTotalsAfterDiscounts,
                brandsWithStaticInsiderThreshold = brandsWithStaticInsiderThreshold,
                currencyUnit = currencyUnit,
                hasInsiderWaivedThresholdOffer = hasInsiderWaivedThresholdOffer,
            )
        } else {
            buildStandardCartMessaging(
                brandCartsV2 = brandCartsV2,
                retailer = retailer,
                brandTotalsAfterDiscounts = brandTotalsAfterDiscounts,
                applicableBenefitsByBrand = applicableBenefitsByBrand,
                freeShippingStatusesByBrand = freeShippingStatusesByBrand,
                applicableBrandTokens = applicableBrandTokens,
                hasInsiderWaivedThresholdOffer = hasInsiderWaivedThresholdOffer,
                brandsWithStaticInsiderThreshold = brandsWithStaticInsiderThreshold,
                isFaireSourceEligibleRetailer = isFaireSourceEligibleRetailer,
            )
        }
    }

    private fun buildRedesignedCartMessaging(
        retailer: CartRetailer,
        brandCartsV2: List<BrandCartV2>,
        applicableBenefitsByBrand: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        brandTotalsAfterDiscounts: Map<Token<BRAND>, FaireMoney>,
        brandsWithStaticInsiderThreshold: Set<Token<BRAND>>,
        currencyUnit: CurrencyUnit,
        hasInsiderWaivedThresholdOffer: Boolean,
    ): Map<Token<BRAND>, InsiderMessagingData> {
        val insiderInformationMessagesByBrand = insiderInformationMessageGenerator.buildCartRedesignMessages(
            retailer = retailer,
            applicableInsiderBenefits = applicableBenefitsByBrand,
            brandToItemTotal = brandTotalsAfterDiscounts,
            currencyUnit = currencyUnit,
            hasInsiderWaivedThresholdOffer = hasInsiderWaivedThresholdOffer,
            brandsWithStaticInsiderThreshold = brandsWithStaticInsiderThreshold,
        )

        return brandCartsV2.associate { brandCartV2 ->
            val brandToken = brandCartV2.brandToken!!.toToken<BRAND>()
            val insiderInformationMessage = insiderInformationMessagesByBrand[brandToken]

            val messaging = InsiderMessagingData(
                belowCheckInsiderInformationMessage = insiderInformationMessage,
                statusBadge = null,
                generalInsiderInformationMessages = listOf(),
                insiderBenefits = applicableBenefitsByBrand[brandToken],
            )

            brandToken to messaging
        }
    }

    private fun buildStandardCartMessaging(
        brandCartsV2: List<BrandCartV2>,
        retailer: CartRetailer,
        brandTotalsAfterDiscounts: Map<Token<BRAND>, FaireMoney>,
        applicableBenefitsByBrand: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        freeShippingStatusesByBrand: Map<Token<BRAND>, List<FreeShippingStatus>>,
        applicableBrandTokens: List<Token<BRAND>>,
        hasInsiderWaivedThresholdOffer: Boolean,
        brandsWithStaticInsiderThreshold: Set<Token<BRAND>>,
        isFaireSourceEligibleRetailer: Boolean,
    ): Map<Token<BRAND>, InsiderMessagingData> {
        val faireSourceBrandTokens = if (isFaireSourceEligibleRetailer) {
            brandCartsV2
                .filter { it.fulfilledByFaireBenefitsType == FULFILLED_BY_FAIRE_LAUNCH_BENEFITS }
                .mapToSet { it.brandToken!!.toToken<BRAND>() }
        } else {
            setOf()
        }

        val insiderInformationMessages = insiderInformationMessageGenerator.buildCartInformationMessages(
            retailer = retailer,
            brandToCartTotal = brandTotalsAfterDiscounts,
            applicableInsiderBenefits = applicableBenefitsByBrand,
            freeShippingStatusesByBrand = freeShippingStatusesByBrand,
            hasInsiderWaivedThresholdOffer = hasInsiderWaivedThresholdOffer,
            brandsWithStaticInsiderThreshold = brandsWithStaticInsiderThreshold,
            faireSourceBrandTokens = faireSourceBrandTokens,
        )

        val insiderBadges = insiderInformationMessageGenerator.getInsiderStatusBadges(retailer, applicableBrandTokens)

        return brandCartsV2.associate { brandCartV2 ->
            val brandToken = brandCartV2.brandToken!!.toToken<BRAND>()
            val belowCheckInsiderInformationMessage = insiderInformationMessages[brandToken]?.firstOrNull { message ->
                message.position != InformationMessage.Position.BELOW_ORDER_MINIMUM
            }

            val messaging = InsiderMessagingData(
                belowCheckInsiderInformationMessage = belowCheckInsiderInformationMessage,
                statusBadge = insiderBadges[brandToken] ?: brandCartV2.statusBadge,
                generalInsiderInformationMessages = insiderInformationMessages[brandToken] ?: listOf(),
                insiderBenefits = applicableBenefitsByBrand[brandToken],
            )

            brandToken to messaging
        }
    }
}

data class InsiderMessagingData(
    val belowCheckInsiderInformationMessage: InformationMessage?,
    val generalInsiderInformationMessages: List<InformationMessage>,
    val statusBadge: InformationMessage?,
    val insiderBenefits: ApplicableMembershipBenefits?,
) {
    val redesignedInsiderLabel: InsiderLabel? = belowCheckInsiderInformationMessage?.let { message ->
        message.label?.let { InsiderLabel(text = it, hasWaivedThreshold = message.hasWaivedThreshold) }
    }
}
