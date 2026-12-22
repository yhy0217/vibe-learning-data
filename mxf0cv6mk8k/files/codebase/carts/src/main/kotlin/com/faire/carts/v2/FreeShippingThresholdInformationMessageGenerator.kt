package com.faire.carts.v2

import com.faire.brand.promos.FaireFundedPromo
import com.faire.carts.ReachedMinimumCalculator
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.money.isPositiveAmount
import com.faire.core.protos.ShippingWindow
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NONZERO
import com.faire.localization.StringTranslator
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.ShipmentGroup
import com.faire.proto.data.ApplicableMembershipBenefits
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingReason
import com.faire.proto.data.GuaranteedShippingExplanation.GMVUntilFreeShippingExplanation
import com.faire.proto.data.InformationMessage
import com.faire.proto.data.InformationMessage.Type.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.retailers.insider.isFreeShippingType
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentSetting.FREE_SHIPPING_THRESHOLDS_ICON_URL
import com.faire.shipments.cost.BrandAndShippingWindow
import com.faire.shipments.cost_prediction.BrandLowestTierFreeShippingPromoFetcher
import com.faire.shipments.cost_prediction.GmvUntilThresholdResult
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class FreeShippingThresholdInformationMessageGenerator @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val moneyFormatter: MoneyFormatter,
    private val settings: Settings,
    private val lowestTierFreeShippingPromoFetcher: BrandLowestTierFreeShippingPromoFetcher,
) {
    fun applyCartInformationMessage(
        brandCartV2: BrandCartV2,
        brandPromoCollections: Collection<BrandPromoCollection>,
        faireFundedPromo: FaireFundedPromo?,
        applicableBenefitsByBrand: Map<Token<BRAND>, ApplicableMembershipBenefits>,
        freeShippingThresholdByShippingWindow: Map<BrandAndShippingWindow, GmvUntilThresholdResult>,
        gmvUntilFreeShippingThreshold: GMVUntilFreeShippingExplanation?,
        useCombinedShipmentWindows: Boolean,
    ): BrandCartV2 {
        val brandToken = brandCartV2.brandToken!!.toToken<BRAND>()
        val isAboveMinimum = ReachedMinimumCalculator.isAboveMinimum((brandCartV2))
        val hasOtherFreeShipping = hasOtherFreeShipping(brandCartV2, faireFundedPromo, applicableBenefitsByBrand)
        val shipmentGroups = if (!hasOtherFreeShipping) {
            applyShipmentGroupInformationMessage(
                brandToken = brandToken,
                freeShippingThresholdByShippingWindow = freeShippingThresholdByShippingWindow,
                freeShippingThresholdMinAmount = gmvUntilFreeShippingThreshold?.freeShippingThresholdMinAmount,
                shipmentGroups = brandCartV2.shipmentGroups,
                requestedShipDate = brandCartV2.requestedShipDate,
                brandPromoCollections = brandPromoCollections,
                isAboveMinimum = isAboveMinimum,
            )
        } else {
            brandCartV2.shipmentGroups
        }
        val informationMessage = if (!hasOtherFreeShipping) {
            resolveBrandLevelInformationMessage(
                brandCartV2 = brandCartV2,
                shipmentGroups = shipmentGroups,
                gmvUntilFreeShippingThreshold = gmvUntilFreeShippingThreshold,
                brandPromoCollections = brandPromoCollections,
                useCombinedShipmentWindows = useCombinedShipmentWindows,
            )
        } else {
            null
        }

        return brandCartV2.copy(
            freeShippingThresholdInformationMessage = informationMessage,
            shipmentGroups = shipmentGroups,
        )
    }

    private fun resolveBrandLevelInformationMessage(
        brandCartV2: BrandCartV2,
        shipmentGroups: List<ShipmentGroup>,
        gmvUntilFreeShippingThreshold: GMVUntilFreeShippingExplanation?,
        brandPromoCollections: Collection<BrandPromoCollection>,
        useCombinedShipmentWindows: Boolean,
    ): InformationMessage? {
        if (useCombinedShipmentWindows) {
            val featuredShipmentGroup = brandCartV2.featuredShipmentGroupIdentifier
                ?.let { identifier -> shipmentGroups.firstOrNull { it.identifier == identifier } }
            if (featuredShipmentGroup != null) {
                return featuredShipmentGroup.freeShippingThresholdInformationMessage
            }
        }

        return gmvUntilFreeShippingThreshold?.let { explanation ->
            getFreeShippingThresholdInformationMessage(
                gmvUntilFreeShippingThresholdExplanation = explanation,
                brandPromoCollections = brandPromoCollections,
            )
        }
    }

    private fun applyShipmentGroupInformationMessage(
        brandToken: Token<BRAND>,
        freeShippingThresholdByShippingWindow: Map<BrandAndShippingWindow, GmvUntilThresholdResult>,
        freeShippingThresholdMinAmount: FaireMoney?,
        shipmentGroups: List<ShipmentGroup>,
        requestedShipDate: Long?,
        brandPromoCollections: Collection<BrandPromoCollection>?,
        isAboveMinimum: Boolean,
    ): List<ShipmentGroup> {
        return shipmentGroups.map { shipmentGroup ->
            val isShipmentAboveMinimum = shipmentGroup.amountBelowMinimum
                ?.let { !it.isPositiveAmount() }
                ?: isAboveMinimum
            if (!isShipmentAboveMinimum) {
                return@map shipmentGroup
            }
            val brandShippingWindow = brandAndShippingWindowForShipmentGroup(
                brandToken = brandToken,
                shipmentGroup = shipmentGroup,
                requestedShipDate = requestedShipDate,
            )
            val gmvUntilThresholdResult = freeShippingThresholdByShippingWindow[brandShippingWindow]
            val informationMessage = gmvUntilThresholdResult?.let { result ->
                val hasLowerTierBrandPromoFreeShipping = lowestTierFreeShippingPromoFetcher
                    .hasLowerBrandPromoFreeShippingThanFreeShippingThreshold(
                        brandPromoCollections = brandPromoCollections,
                        guaranteedFreeShippingThreshold = freeShippingThresholdMinAmount,
                    )
                if (hasLowerTierBrandPromoFreeShipping) {
                    null
                } else {
                    generateFreeShippingThresholdInformationMessage(result.gmvUntilThreshold, result.isAboveFreeShippingThreshold)
                }
            }
            shipmentGroup.copy(
                freeShippingThresholdInformationMessage = informationMessage,
                isAboveFreeShippingThreshold = gmvUntilThresholdResult?.isAboveFreeShippingThreshold,
            )
        }
    }

    private fun brandAndShippingWindowForShipmentGroup(
        brandToken: Token<BRAND>,
        shipmentGroup: ShipmentGroup,
        requestedShipDate: Long?,
    ): BrandAndShippingWindow {
        return BrandAndShippingWindow(
            brandToken = brandToken,
            shippingWindow = shipmentGroup.expectedShipWindowDays?.let {
                ShippingWindow.from(shipmentGroup.expectedShipDate, shipmentGroup.expectedShipWindowDays)
            } ?: requestedShipDate?.let {
                ShippingWindow.from(it, 0)
            },
        )
    }

    private fun getFreeShippingThresholdInformationMessage(
        gmvUntilFreeShippingThresholdExplanation: GMVUntilFreeShippingExplanation,
        brandPromoCollections: Collection<BrandPromoCollection>?,
    ): InformationMessage? {
        val hasLowerTierBrandPromoFreeShipping = lowestTierFreeShippingPromoFetcher
            .hasLowerBrandPromoFreeShippingThanFreeShippingThreshold(
                brandPromoCollections = brandPromoCollections,
                guaranteedFreeShippingThreshold = gmvUntilFreeShippingThresholdExplanation.freeShippingThresholdMinAmount,
            )

        return if (hasLowerTierBrandPromoFreeShipping) {
            null
        } else {
            val gmvUntilFreeShippingThreshold = gmvUntilFreeShippingThresholdExplanation.gmvUntilFreeShippingThreshold!!
            generateFreeShippingThresholdInformationMessage(gmvUntilFreeShippingThreshold)
        }
    }

    private fun hasOtherFreeShipping(
        brandCartV2: BrandCartV2,
        faireFundedPromo: FaireFundedPromo?,
        applicableBenefitsByBrand: Map<Token<BRAND>, ApplicableMembershipBenefits>,
    ): Boolean {
        val hasAppliedBrandPromoFreeShipping = brandCartV2.brandPromos.any { it.freeShipping == true }
        val hasFaireFundedFreeShipping = faireFundedPromo?.freeShipping == true
        val hasInsiderFreeShippingThreshold = applicableBenefitsByBrand[brandCartV2.brandToken!!.toToken()]
            ?.benefits?.any { it.isFreeShippingType() } == true
        val hasFaireDirectFreeShipping = brandCartV2.freeShippingReason == FreeShippingReason.FAIRE_DIRECT_FREE_SHIPPING
        return hasAppliedBrandPromoFreeShipping ||
            hasInsiderFreeShippingThreshold ||
            hasFaireFundedFreeShipping ||
            hasFaireDirectFreeShipping
    }

    private fun generateFreeShippingThresholdInformationMessage(
        gmvUntilFreeShippingThreshold: FaireMoney?,
        isAboveFreeShippingThreshold: Boolean = false,
    ): InformationMessage? {
        val iconUrl = settings.get(FREE_SHIPPING_THRESHOLDS_ICON_URL)
        return when {
            isAboveFreeShippingThreshold ->
                InformationMessage(
                    text = stringTranslator.get("guaranteed_shipping.cart_page.meet_free_shipping_threshold_subtitle"),
                    type = GUARANTEED_FREE_SHIPPING_THRESHOLD,
                    textColor = "#7D3E1E",
                    backgroundColor = "#F6EEE4",
                    iconUrl = iconUrl,
                )
            gmvUntilFreeShippingThreshold == null -> null
            else -> {
                val remainingValueFormatted = moneyFormatter.format(gmvUntilFreeShippingThreshold, showCents = NONZERO)
                InformationMessage(
                    text = stringTranslator.get(
                        key = "guaranteed_shipping.cart_page.free_shipping_threshold_subtitle",
                        remainingValueFormatted,
                    ),
                    type = GUARANTEED_FREE_SHIPPING_THRESHOLD,
                    textColor = "#7D3E1E",
                    backgroundColor = "#F6EEE4",
                    iconUrl = iconUrl,
                )
            }
        }
    }
}
