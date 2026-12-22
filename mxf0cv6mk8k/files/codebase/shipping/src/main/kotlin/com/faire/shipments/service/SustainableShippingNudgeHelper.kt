package com.faire.shipments.service

import com.faire.address.Continent
import com.faire.address.Country
import com.faire.common.GeodesicDistance
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.protos.geodesicDistance
import com.faire.localization.StringTranslator
import com.faire.proto.data.ShipmentPricingPolicyType
import com.faire.proto.data.ShippingRate
import com.faire.settings.configurations.data.ShipWithFaireCarrierInfos
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.shipping_rates.data.ShippingRateResultData
import com.faire.shipments.shipping_rates.data.getFaireAdjustedCost
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val THRESHOLD_DISTANCE_KM = 804.672

@Singleton
internal class SustainableShippingNudgeHelper @Inject constructor(
    private val stringTranslator: StringTranslator,
) {
    fun getTagsForRates(
        rates: List<ShippingRateResultData.ShippingRateData>,
        validatedAddresses: ValidatedAddresses,
        brandToken: Token<BRAND>?,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
    ): List<List<ShippingRate.LineItem>> {
        val minPriceByGroundCarrier = minRateByGroundCarrier(
            rates = rates,
            validatedAddresses = validatedAddresses,
            shipmentPricingPolicyType = shipmentPricingPolicyType,
        )
        val sortedRatesForRecommendedTag = sortedRatesForRecommendedTag(
            rates = rates,
            shipmentPricingPolicyType = shipmentPricingPolicyType,
        )
        val lineItemsForRates = rates.map { rate ->
            if (brandToken != null) {
                val recommendedTag = maybeGetRecommendedTag(rate, sortedRatesForRecommendedTag)
                val lowerEmissionTag = maybeGetLowerEmissionTag(rate, minPriceByGroundCarrier)
                listOfNotNull(
                    recommendedTag,
                    lowerEmissionTag,
                )
            } else {
                listOf()
            }
        }

        val everyRateHasLowerEmission = lineItemsForRates.all { lineItems ->
            lineItems.any { lineItem ->
                lineItem.style == ShippingRate.LineItem.LineItemStyle.LOW_EMISSION
            }
        }
        // if every rate has lower emission tags, remove the lower emission tags
        val finalRates = if (everyRateHasLowerEmission) {
            lineItemsForRates.map { lineItems ->
                lineItems.filter { lineItem ->
                    lineItem.style != ShippingRate.LineItem.LineItemStyle.LOW_EMISSION
                }
            }
        } else {
            lineItemsForRates
        }
        return finalRates
    }

    fun maybeGetRecommendedTag(
        currentRate: ShippingRateResultData.ShippingRateData,
        sortedRatesForRecommendedTag: List<ShippingRateResultData.ShippingRateData>,
    ): ShippingRate.LineItem? {
        if (currentRate != sortedRatesForRecommendedTag.firstOrNull()) return null
        return ShippingRate.LineItem(
            message = stringTranslator.get("sustainable.shipping.nudge_recommended_message"),
            // there's no tooltip text for recommended tag
            style = ShippingRate.LineItem.LineItemStyle.RECOMMENDED,
        )
    }

    fun maybeGetLowerEmissionTag(
        currentRate: ShippingRateResultData.ShippingRateData,
        minPriceByGroundCarrier: Map<String, ShippingRateResultData.ShippingRateData>,
    ): ShippingRate.LineItem? {
        if (currentRate != minPriceByGroundCarrier[currentRate.carrierName]) return null
        return ShippingRate.LineItem(
            message = stringTranslator.get("sustainable.shipping.nudge_lower_emission_message"),
            tooltipText = stringTranslator.get("sustainable.shipping.nudge_lower_emission_tool_tip"),
            style = ShippingRate.LineItem.LineItemStyle.LOW_EMISSION,
        )
    }

    fun getTransportType(
        validatedAddresses: ValidatedAddresses,
        carrierName: String,
        serviceName: String,
    ): TransportType {
        val shipFromAddress = validatedAddresses.fromAddress
        val shipToAddress = validatedAddresses.toAddress
        if (isDifferentContinent(shipFromAddress, shipToAddress)) return TransportType.AIR
        if (hasAirInServiceName(serviceName)) return TransportType.AIR
        if (hasGroundInServiceName(serviceName)) return TransportType.GROUND

        if (isAirServiceForCarrier(shipFromAddress, shipToAddress, carrierName, serviceName)) return TransportType.AIR
        if (isGroundServiceForCarrier(shipFromAddress, shipToAddress, carrierName, serviceName)) return TransportType.GROUND

        return TransportType.UNKNOWN
    }

    fun minRateByGroundCarrier(
        rates: List<ShippingRateResultData.ShippingRateData>,
        validatedAddresses: ValidatedAddresses,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
    ): Map<String, ShippingRateResultData.ShippingRateData> {
        return rates
            .filter { it.getFaireAdjustedCost(shipmentPricingPolicyType)?.amountCents != null }
            .filter { getTransportType(validatedAddresses, it.carrierName, it.serviceName) == TransportType.GROUND }
            .groupBy { it.carrierName }
            .mapValues { (_, rates) ->
                rates.sortedWith(
                    compareBy<ShippingRateResultData.ShippingRateData> { shippingRate ->
                        shippingRate.getFaireAdjustedCost(shipmentPricingPolicyType)!!.amountCents
                    } // lowest price
                        .thenByDescending { it.deliveryDays ?: 0 } // highest delivery days
                        .thenBy { it.serviceName }, // the smallest lexicographically service name
                ).first()
            }
    }

    fun sortedRatesForRecommendedTag(
        rates: List<ShippingRateResultData.ShippingRateData>,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
    ): List<ShippingRateResultData.ShippingRateData> {
        return rates
            .filter { it.getFaireAdjustedCost(shipmentPricingPolicyType)?.amountCents != null }
            .sortedWith(
                compareBy<ShippingRateResultData.ShippingRateData> { shippingRate ->
                    shippingRate.getFaireAdjustedCost(shipmentPricingPolicyType)!!.amountCents
                } // lowest price
                    .thenBy { it.deliveryDays ?: Int.MAX_VALUE } // lowest delivery days
                    .thenBy { it.serviceName }, // the smallest lexicographically service name
            )
    }

    private fun isGroundServiceForCarrier(
        shipFromAddress: ExpandedAddress,
        shipToAddress: ExpandedAddress,
        carrierName: String,
        serviceName: String,
    ): Boolean {
        val distanceInKm = shipFromAddress.address.geodesicDistance(shipToAddress.address)?.let {
            GeodesicDistance.milesToKilometers(it)
        }
        for (carrier in Carrier.entries) {
            if (carrier.carrierName.isEqualToCarrier(carrierName)) {
                // either is ground carrier or short distance air
                return carrier.carrierGroundServices.any { it.isEqualToCarrierService(serviceName) }
                    || (
                        carrier.carrierAirServices.any { it.isEqualToCarrierService(serviceName) }
                            && (distanceInKm != null && distanceInKm <= carrier.minDistanceInKm)
                        )
            }
        }
        return false
    }

    private fun isAirServiceForCarrier(
        shipFromAddress: ExpandedAddress,
        shipToAddress: ExpandedAddress,
        carrierName: String,
        serviceName: String,
    ): Boolean {
        val distanceInKm = shipFromAddress.address.geodesicDistance(shipToAddress.address)?.let {
            GeodesicDistance.milesToKilometers(it)
        }
        for (carrier in Carrier.entries) {
            if (carrier.carrierName.isEqualToCarrier(carrierName)) {
                return carrier.carrierAirServices.any { it.isEqualToCarrierService(serviceName) }
                    && distanceInKm != null
                    && distanceInKm > carrier.minDistanceInKm
            }
        }
        return false
    }

    private fun isDifferentContinent(shipFromAddress: ExpandedAddress, shipToAddress: ExpandedAddress): Boolean {
        // this is non-null since it's a validated addresses
        val fromContinent = Continent.getContinentFromCountry(Country.fromIsoCode(shipFromAddress.countryCode)!!)
        val toContinent = Continent.getContinentFromCountry(Country.fromIsoCode(shipToAddress.countryCode)!!)
        return fromContinent != toContinent
    }

    private fun hasAirInServiceName(serviceName: String): Boolean {
        return serviceName.contains("air", ignoreCase = true)
    }

    private fun hasGroundInServiceName(serviceName: String): Boolean {
        return serviceName.contains("ground", ignoreCase = true)
    }

    enum class TransportType {
        AIR,
        GROUND,
        UNKNOWN,
    }

    enum class Carrier(
        val carrierName: String,
        val carrierAirServices: List<String>,
        val carrierGroundServices: List<String>,
        val minDistanceInKm: Double = 0.0,
    ) {
        USPS(
            carrierName = ShipWithFaireCarrierInfos.USPS.carrierName!!,
            carrierAirServices = listOf(
                "Priority",
                "Priority Mail",
                "Express",
                "PriorityMailInternational",
            ),
            carrierGroundServices = listOf(
                "ParcelSelect",
                "Parcel Select",
                "Parcel Select Lightweight",
                "GroundAdvantage",
                "First",
                "First-Class Package Service",
                "First-Class Package Service - Retail",
            ),
            minDistanceInKm = THRESHOLD_DISTANCE_KM, // for now, USPS is the only one that requires this condition
        ),
        UPS(
            carrierName = ShipWithFaireCarrierInfos.UPS.carrierName!!,
            carrierAirServices = listOf(
                "NextDayAir",
                "UPSSaver",
                "Expedited",
                "UPS Worldwide Expedited",
                "UPS Worldwide Express Saver",
                "UPS Next Day Air",
                "UPS 2nd Day Air",
                "UPS Next Day Air Saver",
            ),
            carrierGroundServices = listOf(
                "UPSStandard",
                "UPS Standard",
                "Ground",
                "UPS Ground",
            ),
        ),
        FEDEX(
            carrierName = ShipWithFaireCarrierInfos.FEDEX.carrierName!!,
            carrierAirServices = listOf(
                "INTERNATIONAL_PRIORITY",
                "INTERNATIONAL_ECONOMY",
                "FEDEX_INTERNATIONAL_PRIORITY",
                "FEDEX_INTERNATIONAL_CONNECT_PLUS",
                "PRIORITY_OVERNIGHT",
            ),
            carrierGroundServices = listOf(
                "FEDEX_GROUND",
                "GROUND_HOME_DELIVERY",
                "FEDEX_EXPRESS_SAVER",
                "FEDEX_DISTANCE_DEFERRED",
            ),
        ),
        DHL_EXPRESS(
            carrierName = ShipWithFaireCarrierInfos.DHL.carrierName!!,
            carrierAirServices = listOf(
                "ExpressWorldwideNonDoc",
                "ExpressWorldwideECX",
                "ExpressWorldwide",
            ),
            carrierGroundServices = listOf(
                "EconomySelectNonDoc",
                "EconomySelect",
                "DomesticExpress",
                "DHL SM Parcel Plus Ground",
            ),
        ),
        DPDUK(
            carrierName = ShipWithFaireCarrierInfos.DPDUK.carrierName!!,
            carrierAirServices = listOf(),
            carrierGroundServices = listOf(),
        ),
        SUREPOST(
            carrierName = ShipWithFaireCarrierInfos.SUREPOST.carrierName!!,
            carrierAirServices = listOf(),
            carrierGroundServices = listOf(
                "SurePostOver1Lb",
                "SurePostUnder1Lb",
            ),
        ),
    }
}
