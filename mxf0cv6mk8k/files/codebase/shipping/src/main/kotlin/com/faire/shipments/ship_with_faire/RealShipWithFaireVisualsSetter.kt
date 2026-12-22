package com.faire.shipments.ship_with_faire

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.data.ShipmentPricingPolicyType
import com.faire.proto.data.ShippingRate
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.backend_views.BrandShippingCarrierViewQueries
import com.faire.shipments.service.SustainableShippingNudgeHelper
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealShipWithFaireVisualsSetter @Inject constructor(
    private val sustainableShippingNudgeHelper: SustainableShippingNudgeHelper,
    @CrdbDefaultCustom private val transactor: Transactor,
) : ShipWithFaireVisualsSetter {
    override fun setVisuals(
        rates: List<ShippingRateResultData.ShippingRateData>,
        brandToken: Token<BRAND>,
        validatedAddresses: ValidatedAddresses,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
    ): List<ShippingRateResultData.ShippingRateData> {
        val ratesWithLineItems = setLineItems(
            rates = rates,
            brandToken = brandToken,
            validatedAddresses = validatedAddresses,
            shipmentPricingPolicyType = shipmentPricingPolicyType,
        )
        return setInitialViewStates(ratesWithLineItems, brandToken)
    }

    private fun setLineItems(
        rates: List<ShippingRateResultData.ShippingRateData>,
        brandToken: Token<BRAND>,
        validatedAddresses: ValidatedAddresses,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
    ): List<ShippingRateResultData.ShippingRateData> {
        // the tags are returned in the same order as the rates
        val tagsForRates = sustainableShippingNudgeHelper.getTagsForRates(
            rates = rates,
            validatedAddresses = validatedAddresses,
            brandToken = brandToken,
            shipmentPricingPolicyType = shipmentPricingPolicyType,
        )

        return rates.mapIndexed { index, rate ->
            rate.copy(lineItems = tagsForRates[index])
        }
    }

    private fun setInitialViewStates(
        rates: List<ShippingRateResultData.ShippingRateData>,
        brandToken: Token<BRAND>,
    ): List<ShippingRateResultData.ShippingRateData> {
        val preferredCarriers = transactor.callReplicaReadOnly { session ->
            BrandShippingCarrierViewQueries.getCarriersForBrand(session, brandToken)
        }.mapToSet {
            it.shipmentCarrier.easyPostName
        }

        return rates.mapIndexed { index, rate ->
            // We assume rates are sorted by [RealShipWithFaireRateSorter] and the first rate should be visible
            rate.copy(
                initialViewState = if (index == 0 || (rate.carrierName in preferredCarriers && !rate.reasonRequired)) {
                    ShippingRate.ViewState.VISIBLE
                } else {
                    ShippingRate.ViewState.COLLAPSED
                },
            )
        }
    }
}
