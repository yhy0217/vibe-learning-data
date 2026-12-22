package com.faire.shipments.ship_with_faire

import com.faire.address.Country
import com.faire.address.contains
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.bpsToRate
import com.faire.common.currencyOf
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.compareTo
import com.faire.core.money.moneyOf
import com.faire.core.money.plus
import com.faire.core.money.times
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.ShipWithFaireAvailabilityServicesOverride.CarrierServiceOverride
import com.faire.proto.data.ShipWithFaireAvailabilityServicesOverride.CarrierServiceOverride.FEDEX_2ND_DAY
import com.faire.proto.data.ShipWithFaireAvailabilityServicesOverride.CarrierServiceOverride.UPS_2ND_DAY
import com.faire.proto.data.ShipWithFaireAvailabilityServicesOverride.CarrierServiceOverride.USPS_PRIORITY
import com.faire.proto.data.ShipmentPricingPolicyType
import com.faire.proto.shipping.CarrierInfo
import com.faire.proto.shipping.CarrierMessage
import com.faire.proto.shipping.CarrierService
import com.faire.settings.CoreInternationalSettings.TRACKED_CURRENCY_CODES
import com.faire.settings.Settings
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_PRICE_GUARDRAIL_BPS
import com.faire.settings.ShipWithFaireSetting.SHIP_WITH_FAIRE_PRICE_GUARDRAIL_USD_CENTS
import com.faire.ship_with_faire.CarrierServiceOverrideUtils
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.service.ShippingRateAdjuster
import com.faire.shipments.shipping_rates.data.CarrierServiceFilterData
import com.faire.shipments.shipping_rates.data.ShippingRateResultData.ShippingRateData
import com.faire.shipments.shipping_rates.data.getFaireAdjustedCost
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
internal class RealShipWithFaireRateFilterer @Inject constructor(
    private val shipWithFaireAvailabilityServicesOverrideService: ShipWithFaireAvailabilityServicesOverrideService,
    private val settings: Settings,
    private val shippingRateAdjuster: ShippingRateAdjuster,
) : ShipWithFaireRateFilterer {
    override fun filter(
        brandToken: Token<BRAND>,
        rates: List<ShippingRateData>,
        availableCarriers: List<CarrierInfo>,
        carrierMessages: List<CarrierMessage>,
        currencyConversionDateTime: DateTime?,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
        carrierServiceFilterData: CarrierServiceFilterData,
    ): List<ShippingRateData> {
        val carrierServiceOverrides = shipWithFaireAvailabilityServicesOverrideService
            .getAllowedCarrierServiceOverride(brandToken)
            .mapNotNull { it.carrierServiceOverride }

        // Temporary diagnostic for FD-346589: only log when overrides exist so we do not index an
        // event on every SwF rate-filter request (most brands have none). Safe to remove once
        // expedited services are observably flowing through SwF responses again.
        if (carrierServiceOverrides.isNotEmpty()) {
            logger.info(
                message = "SwF rate filter resolved overrides",
                metadata = mapOf(
                    "brandToken" to brandToken,
                    "overrideCount" to carrierServiceOverrides.size,
                    "overrides" to carrierServiceOverrides.joinToString(",") { it.name },
                ),
            )
        }

        return rates
            .filterAvailableCarrierServices(
                carrierServiceOverrides = carrierServiceOverrides,
                carrierServiceFilterData = carrierServiceFilterData,
                availableCarriers = availableCarriers,
            )
            .filterNotCarrierWithErrors(carrierMessages)
            .filterByPriceGuardrails(
                brandToken = brandToken,
                carrierServiceOverrides = carrierServiceOverrides,
                currencyConversionDateTime = currencyConversionDateTime,
                shipmentPricingPolicyType = shipmentPricingPolicyType,
            )
    }

    override fun filterSupportedCurrencies(
        rates: List<ShippingRateData>,
    ): List<ShippingRateData> {
        val supportedCurrencies = settings.get(TRACKED_CURRENCY_CODES)
        return rates.filter { it.faireNonAdjustedCost.currency in supportedCurrencies }
    }

    private fun List<ShippingRateData>.filterAvailableCarrierServices(
        carrierServiceOverrides: List<CarrierServiceOverride>,
        carrierServiceFilterData: CarrierServiceFilterData,
        availableCarriers: List<CarrierInfo>,
    ): List<ShippingRateData> {
        val availableServicesByCarrierName = availableCarriers
            .filter { it.carrierName != null }
            .associate { info ->
                val availableServiceIds = info.availableServices
                    .asSequence()
                    .filter { it.buyable == true && it.serviceId != null }
                    .filter { isCarrierServiceAvailable(carrierServiceOverrides, it) }
                    .filter { keepFedexFicpService(carrierServiceFilterData, it) }
                    .filter { keepUpsForFoodAndBeverage(carrierServiceFilterData, it) }
                    .map { it.serviceId!!.lowercase() } // Shipping rates store the id instead of name
                    .toList()
                info.carrierName!!.lowercase() to availableServiceIds
            }
        return this.filter {
            it.serviceName.lowercase() in availableServicesByCarrierName[it.carrierName.lowercase()].orEmpty()
        }
    }

    private fun List<ShippingRateData>.filterNotCarrierWithErrors(carrierMessages: List<CarrierMessage>): List<ShippingRateData> {
        val carrierNamesWithCarrierMessages = carrierMessages.map { it.carrierName?.lowercase() }
        return this.filterNot { it.carrierName.lowercase() in carrierNamesWithCarrierMessages }
    }

    private fun List<ShippingRateData>.getCheapestServicePerCarrier(
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
    ): List<ShippingRateData> {
        return this
            .groupBy { it.carrierName.lowercase() }
            .values
            .map { it.getCheapestRate(shipmentPricingPolicyType) }
    }

    private fun List<ShippingRateData>.filterByPriceGuardrails(
        brandToken: Token<BRAND>,
        carrierServiceOverrides: List<CarrierServiceOverride>,
        currencyConversionDateTime: DateTime?,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
    ): List<ShippingRateData> {
        if (this.isEmpty()) {
            return this
        }
        val cheapestRate = this.getCheapestRate(shipmentPricingPolicyType)
        val filteredRates = this
            .filterByUsdCentsPriceGuardrail(
                brandToken = brandToken,
                carrierServiceOverrides = carrierServiceOverrides,
                cheapestRate = cheapestRate,
                currencyConversionDateTime = currencyConversionDateTime,
                shipmentPricingPolicyType = shipmentPricingPolicyType,
            )
            .filterByBpsPriceGuardrail(brandToken, carrierServiceOverrides, cheapestRate, shipmentPricingPolicyType)
            .toSet()

        // We leave at least one carrier per service even after the price guardrails
        val cheapestServicePerCarrier = this.getCheapestServicePerCarrier(shipmentPricingPolicyType).toSet()
        return (cheapestServicePerCarrier + filteredRates).toList()
    }

    private fun isCarrierServiceAvailable(
        carrierServiceOverrides: List<CarrierServiceOverride>,
        carrierService: CarrierService,
    ): Boolean {
        val carrierServiceData = carrierService.toCarrierServiceOverride()
        val restrictedExpeditedOptions = listOf(FEDEX_2ND_DAY, UPS_2ND_DAY)

        return if (carrierServiceData in restrictedExpeditedOptions) {
            carrierServiceData in carrierServiceOverrides
        } else {
            true
        }
    }

    private fun keepFedexFicpService(
        carrierServiceFilterData: CarrierServiceFilterData,
        carrierService: CarrierService,
    ): Boolean {
        val carrier = carrierService.carrierName?.uppercase() ?: return true
        val service = carrierService.serviceId?.uppercase() ?: return true
        return (
            carrier != "FEDEX"
                || service != "FEDEX_INTERNATIONAL_CONNECT_PLUS"
                || carrierServiceFilterData.shipsFromCountry !in CountryGroup.ANZ
                || carrierServiceFilterData.shipsToCountry != Country.USA
            )
    }

    private fun List<ShippingRateData>.filterByUsdCentsPriceGuardrail(
        brandToken: Token<BRAND>,
        carrierServiceOverrides: Collection<CarrierServiceOverride>,
        cheapestRate: ShippingRateData,
        currencyConversionDateTime: DateTime?,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
    ): List<ShippingRateData> {
        val usdCentsGuardrail = settings.get(brandToken, SHIP_WITH_FAIRE_PRICE_GUARDRAIL_USD_CENTS) ?: 0L
        if (usdCentsGuardrail <= 0L) {
            return this
        }

        val threshold = cheapestRate.getFaireAdjustedCost(shipmentPricingPolicyType)!! + shippingRateAdjuster.convertMoneyToCurrency(
            amount = moneyOf(usdCentsGuardrail, USD),
            toCurrencyUnit = currencyOf(cheapestRate.getFaireAdjustedCost(shipmentPricingPolicyType)!!.currency)!!,
            currencyConversionDateTime = currencyConversionDateTime,
        )
        return this.filter { shippingRate ->
            shippingRate.getFaireAdjustedCost(shipmentPricingPolicyType)!! <= threshold
                || skipPriceGuardrail(carrierServiceOverrides, shippingRate)
        }
    }

    private fun List<ShippingRateData>.filterByBpsPriceGuardrail(
        brandToken: Token<BRAND>,
        carrierServiceOverrides: Collection<CarrierServiceOverride>,
        cheapestRate: ShippingRateData,
        shipmentPricingPolicyType: ShipmentPricingPolicyType,
    ): List<ShippingRateData> {
        val bpsGuardrail = settings.get(brandToken, SHIP_WITH_FAIRE_PRICE_GUARDRAIL_BPS) ?: 0L
        if (bpsGuardrail <= 0L) {
            return this
        }
        val threshold = cheapestRate.getFaireAdjustedCost(shipmentPricingPolicyType)!! * (1.0 + bpsGuardrail.bpsToRate())
        return this.filter { shippingRate ->
            shippingRate.getFaireAdjustedCost(shipmentPricingPolicyType)!! <= threshold
                || skipPriceGuardrail(carrierServiceOverrides, shippingRate)
        }
    }

    private fun List<ShippingRateData>.getCheapestRate(shipmentPricingPolicyType: ShipmentPricingPolicyType): ShippingRateData {
        return this.sortedBy { it.getFaireAdjustedCost(shipmentPricingPolicyType)!!.amountCents }.first()
    }

    private fun skipPriceGuardrail(
        carrierServiceOverrides: Collection<CarrierServiceOverride>,
        shippingRateData: ShippingRateData,
    ): Boolean {
        val carrierServiceData = shippingRateData.toCarrierServiceOverride()
        val skipGuardrailShippingOptions = listOf(FEDEX_2ND_DAY, UPS_2ND_DAY, USPS_PRIORITY)

        return if (carrierServiceData in skipGuardrailShippingOptions) {
            carrierServiceData in carrierServiceOverrides
        } else {
            false
        }
    }

    private fun keepUpsForFoodAndBeverage(
        carrierServiceFilterData: CarrierServiceFilterData,
        carrierService: CarrierService,
    ): Boolean {
        val carrier = carrierService.carrierName?.uppercase() ?: return true
        return (
            carrier != ShipmentCarrier.UPS.easyPostName
                || !carrierServiceFilterData.brandOrderContainsFoodAndBeverageProducts
                || carrierServiceFilterData.shipsFromCountry == Country.USA
                || carrierServiceFilterData.shipsToCountry != Country.USA
            )
    }

    private fun CarrierService.toCarrierServiceOverride(): CarrierServiceOverride {
        return CarrierServiceOverrideUtils.carrierAndServiceToCarrierServiceOverride(
            carrier = this.carrierName ?: "",
            service = this.serviceId ?: "",
        )
    }

    private fun ShippingRateData.toCarrierServiceOverride(): CarrierServiceOverride {
        return CarrierServiceOverrideUtils.carrierAndServiceToCarrierServiceOverride(
            carrier = this.carrierName,
            service = this.serviceName,
        )
    }
}
