package com.faire.shipments.producers

import com.faire.core.env.Env
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.shipping.CarrierMessage
import com.faire.settings.Settings
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.ShipmentCarrier.UPS
import com.faire.shipments.ShipmentCarrier.UPS_DAP
import com.faire.shipments.ShipmentCarrier.UPS_SUREPOST
import com.faire.shipments.qualifiers.ForGeneralCarriersProducer
import com.faire.shipments.qualifiers.ForUpsDapProducer
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import com.faire.shipments.ups_dap.CoreShipmentSetting.ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val REGULAR_UPS_CARRIERS = setOf(UPS, UPS_SUREPOST)

@Singleton
internal class CarrierRatesOutputProducer @Inject constructor(
    private val settings: Settings,
    private val env: Env,
) : Producer {
    @Produces
    fun produces(
        input: CarrierRatesGraph.Input,
        @ForGeneralCarriersProducer generalShippingRateResultData: ShippingRateResultData,
        @ForUpsDapProducer upsDapShippingRateResultData: ShippingRateResultData,
        dtfsShippingRateResultData: List<ShippingRateResultData>,
    ): CarrierRatesGraph.Output {
        // We can sum the results here because of the following:
        // - Even though shippingRatesData is a list of Pair<Parcel, List<ShippingRateData>>, we don't actually use the Parcel portion
        // - [RealShipmentService.getShippingRates] method flatten the pair list into single rate list
        // - [RealShipmentService.combineRatesByCarrierService] group them by carrier service
        // UDTF is an experiment setting for users ordering from USA -> EUR for select EUR countries. UPS DAP can also be enabled
        // for USA-origin international shipments, but we prioritize UDTF rates over UPS DAP rates when they overlap.
        val generalShippingRateResultDataForOutput = generalShippingRateResultData.maybeFilterRegularUpsRates(
            input = input,
            upsDapShippingRateResultData = upsDapShippingRateResultData,
        )

        val shippingRatesData = when {
            env.isSandbox -> {
                // Rates from FakeEasyPostModule will be returned in sandbox
                generalShippingRateResultDataForOutput.shippingRatesData
            }
            input.dutiesTaxesAndFeesBilledToFaire -> {
                dtfsShippingRateResultData.flatMap { it.shippingRatesData }
            }
            input.enableUpsDap -> {
                generalShippingRateResultDataForOutput.shippingRatesData + upsDapShippingRateResultData.shippingRatesData
            }
            else -> listOf()
        }

        val (carrierMessages, upsDapErrorMessage) = when {
            env.isSandbox -> {
                // Messages from FakeEasyPostModule will be returned in sandbox
                generalShippingRateResultDataForOutput.carrierMessages to null
            }
            input.dutiesTaxesAndFeesBilledToFaire -> {
                dtfsShippingRateResultData.flatMap { it.carrierMessages } to null
            }
            input.enableUpsDap -> {
                generalShippingRateResultDataForOutput.carrierMessages + upsDapShippingRateResultData.carrierMessages to
                    upsDapShippingRateResultData.upsDapErrorMessage
            }
            else -> listOf<CarrierMessage>() to null
        }

        return CarrierRatesGraph.Output(
            shippingRateResultData = ShippingRateResultData(
                shippingRatesData = shippingRatesData,
                carrierMessages = carrierMessages,
                upsDapErrorMessage = upsDapErrorMessage,
            ),
        )
    }

    private fun ShippingRateResultData.maybeFilterRegularUpsRates(
        input: CarrierRatesGraph.Input,
        upsDapShippingRateResultData: ShippingRateResultData,
    ): ShippingRateResultData {
        if (input.dutiesTaxesAndFeesBilledToFaire || !input.enableUpsDap) {
            return this
        }
        if (!settings.get(ENABLE_UPS_FALLBACK_FROM_UPS_DAP_FOR_BLACKLISTED_ADDRESSES_260512)) {
            return this
        }
        if (!upsDapShippingRateResultData.hasUpsDapRates()) {
            return this
        }

        return copy(
            shippingRatesData = shippingRatesData
                .mapNotNull { (parcel, rates) ->
                    val filteredRates = rates.filterNot { rate ->
                        ShipmentCarrier.fromEasyPostString(rate.carrierName) in REGULAR_UPS_CARRIERS
                    }
                    if (filteredRates.isEmpty()) null else parcel to filteredRates
                },
            carrierMessages = carrierMessages.filterNot { message ->
                ShipmentCarrier.fromEasyPostString(message.carrierName) in REGULAR_UPS_CARRIERS
            },
        )
    }

    private fun ShippingRateResultData.hasUpsDapRates(): Boolean {
        return shippingRatesData.any { (_, rates) ->
            rates.any { rate -> ShipmentCarrier.fromEasyPostString(rate.carrierName) == UPS_DAP }
        }
    }
}
