package com.faire.vendor.easypost.api

import com.faire.address.Country
import com.faire.common.Money
import com.faire.common.mapNotNullToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.div
import com.faire.core.money.moneyOf
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.proto.easypost.EasyPostCarrierService
import com.faire.proto.easypost.EasyPostOrder
import com.faire.proto.easypost.EasyPostRate
import com.faire.proto.easypost.EasyPostShipment
import com.faire.shipments.CustomsInfoRequirement
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.getCustomsInfoRequirementForShippingDestination
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import org.joda.money.CurrencyUnit
import kotlin.collections.contains

private val logger = Logger.getLogger(ProductArea.SHIPPING)

private val carriersToFix = setOf(
    ShipmentCarrier.FEDEX.easyPostName,
    ShipmentCarrier.UPS.easyPostName,
    ShipmentCarrier.UPS_DAP.easyPostName,
    ShipmentCarrier.DHL_EXPRESS.easyPostName,
)

private val gson: Gson = GsonBuilder().create()

private const val SELECTED_RATE_CARRIER_METADATA_KEY = "selected_rate_carrier"
private const val NUMBER_OF_SHIPMENTS_METADATA_KEY = "number_of_shipments"
private const val CANARY_ISLANDS_COUNTRY_CODE = "IC"

// FedEx returns $0.01 on non-first shipments where we expect no selected rate; treat anything at or
// below this threshold as "no selected rate present" for validation purposes.
private const val MISSING_SELECTED_RATE_MAX_CENTS = 1L

internal enum class MultiParcelValidationReason {
    DUPLICATED_RATES_NOT_EQUAL,
    DUPLICATED_RATE_MISSING_ON_SHIPMENT,
    FIRST_SHIPMENT_MISSING_SELECTED_RATE,
    FIRST_SHIPMENT_MISSING_CUSTOMS_INFO,
    NON_FIRST_SHIPMENT_HAS_SELECTED_RATE,
}

/**
 * Fixes orders with multiple shipments, since EasyPost has some odd quirks.
 */
internal fun EasyPostOrder.fixRates(
    carriersWithDuplicatedRate: List<String> = listOf(),
): EasyPostOrder {
    // If we have multiple carrier accounts, easypost will pick the account to use for us.
    // We should be specifying the accounts to use when we create the order
    for (shipment in shipments) {
        shipment.rates.groupBy({ it.getEasyPostCarrierService() }, { it.carrier_account_id })
            .mapValues { it.value.distinct() }
            .filter { it.value.size > 1 }
            .forEach {
                logger.error("Found duplicate easypost carrier accounts for ${it.key.carrier}: ${it.value.joinToString()}")
            }
    }

    val originalRatesUninflatedRatePopulatedOrder = copy(
        shipments = shipments.map { shipment ->
            shipment.copy(
                selected_rate = shipment.selected_rate?.populateOriginalRate()?.copy(
                    uninflated_rate = shipment.selected_rate?.rate,
                ),
            )
        },
    )

    val numberOfShipments = shipments.size

    if (numberOfShipments == 1) {
        return originalRatesUninflatedRatePopulatedOrder
    }

    validateMultiParcelOrder(carriersWithDuplicatedRate)

    // For multi-shipment orders, certain carrier rates are only on the first shipment.
    // The rate is the sum of all the shipments, so we have to divide by the number of shipments.
    val fixedRates = shipments.first().rates
        .asSequence()
        .filter { it.carrier in carriersToFix }
        .map { it.fixRate(numberOfShipments) }

    logger.info("EasyPostOrder before fixing rates: ${gson.toJson(this)}")
    logger.info(
        "Selected Rate before fixing " + shipments.joinToString("\n") { easyPostShipment ->
            "rate: ${easyPostShipment.selected_rate?.rate} " +
                "list_rate: ${easyPostShipment.selected_rate?.list_rate} " +
                "retail_rate: ${easyPostShipment.selected_rate?.retail_rate} " +
                "faire_rate: ${easyPostShipment.selected_rate?.faire_rate}"
        },
        shipments.selectedRateLogMetadata(),
    )

    val selectedRates = shipments.mapNotNull { it.selected_rate }
    val defaultSelectedRate = if (selectedRates.size == 1 && selectedRates.first().carrier in carriersWithDuplicatedRate) {
        shipments.firstNotNullOf { it.selected_rate }
    } else {
        null
    }

    val fixedOrder = originalRatesUninflatedRatePopulatedOrder.copy(
        shipments = originalRatesUninflatedRatePopulatedOrder.shipments.map { shipment ->
            val rates = shipment.rates.filter { it.carrier !in carriersToFix } + fixedRates

            val selectedRate = shipment.selected_rate ?: defaultSelectedRate
            val fixedSelectedRate = if (selectedRate?.carrier in carriersWithDuplicatedRate) {
                selectedRate?.fixRate(numberOfShipments)
            } else {
                selectedRate
            }
            shipment.copy(rates = rates, selected_rate = fixedSelectedRate)
        },
    )
    logger.info("EasyPostOrder after fixing rates: ${gson.toJson(fixedOrder)}")
    logger.info(
        "Selected Rate after fixing " + fixedOrder.shipments.joinToString("\n") { easyPostShipment ->
            "rate: ${easyPostShipment.selected_rate?.rate} " +
                "list_rate: ${easyPostShipment.selected_rate?.list_rate} " +
                "retail_rate: ${easyPostShipment.selected_rate?.retail_rate} " +
                "faire_rate: ${easyPostShipment.selected_rate?.faire_rate}"
        },
        fixedOrder.shipments.selectedRateLogMetadata(),
    )
    return fixedOrder
}

private fun List<EasyPostShipment>.selectedRateLogMetadata(): Map<String, Any> {
    return mapOf(
        SELECTED_RATE_CARRIER_METADATA_KEY to selectedRateCarrier(),
        NUMBER_OF_SHIPMENTS_METADATA_KEY to size,
    )
}

private fun List<EasyPostShipment>.selectedRateCarrier(): String {
    return asSequence()
        .mapNotNull { it.selected_rate?.carrier }
        .distinct()
        .joinToString()
}

private fun EasyPostRate.fixRate(numberOfShipments: Int): EasyPostRate {
    require(carrier in carriersToFix) { "$carrier is not in $carriersToFix" }

    val fixedRate = MoneyFormatter.formatWithLocale(
        CurrencyLocaleKey.USA_ENGLISH,
        moneyOf(checkNotNull(Money.toCents(rate)) { "rate is $rate in $this" }, CurrencyUnit.USD) / numberOfShipments,
        showCurrencySymbol = false,
        showCents = MoneyFormatter.ShowCents.NONZERO,
    )

    val fixedListRate = list_rate?.let { rate ->
        MoneyFormatter.formatWithLocale(
            CurrencyLocaleKey.USA_ENGLISH,
            moneyOf(rate, CurrencyUnit.USD) / numberOfShipments,
            showCurrencySymbol = false,
            showCents = MoneyFormatter.ShowCents.NONZERO,
        )
    }

    val fixedRetailRate = retail_rate?.let { rate ->
        MoneyFormatter.formatWithLocale(
            CurrencyLocaleKey.USA_ENGLISH,
            moneyOf(rate, CurrencyUnit.USD) / numberOfShipments,
            showCurrencySymbol = false,
            showCents = MoneyFormatter.ShowCents.NONZERO,
        )
    }

    return copy(
        rate = fixedRate,
        list_rate = fixedListRate,
        retail_rate = fixedRetailRate,
        uninflated_rate = fixedRate,
    )
}

private fun EasyPostRate.populateOriginalRate(): EasyPostRate {
    return copy(
        original_retail_rate = original_retail_rate ?: retail_rate,
        original_list_rate = original_list_rate ?: list_rate,
        original_rate = original_rate ?: rate,
    )
}

private fun EasyPostRate.getEasyPostCarrierService(): EasyPostCarrierService {
    return EasyPostCarrierService(
        carrier = carrier,
        service = service,
    )
}

/**
 * Validates that the EasyPost response for a multi-parcel order matches our assumptions.
 * Emits a single warn log tagged with the reason(s) if any assumption fails.
 * Observation-only — does not mutate the order.
 */
private fun EasyPostOrder.validateMultiParcelOrder(carriersWithDuplicatedRate: List<String>) {
    if (shipments.size <= 1) return

    val reasons = mutableSetOf<MultiParcelValidationReason>()
    val carriersSeen = shipments.mapNotNullToSet { it.selected_rate?.carrier }

    for (carrier in carriersSeen) {
        when (carrier) {
            in carriersWithDuplicatedRate -> reasons += findDuplicatedRateFailures(carrier)
            in carriersToFix -> reasons += findFirstShipmentOnlyRateFailures(carrier)
        }
    }

    if (requiresCustomsInfo() && shipments.first().customs_info == null) {
        reasons += MultiParcelValidationReason.FIRST_SHIPMENT_MISSING_CUSTOMS_INFO
    }

    if (reasons.isNotEmpty()) {
        logger.warn(
            message = "EasyPost multi-parcel validation failed",
            metadata = mapOf(
                "reason" to reasons.map { it.name }.sorted(),
                "carrier" to carriersSeen.sorted(),
                NUMBER_OF_SHIPMENTS_METADATA_KEY to shipments.size,
            ),
        )
    }
}

private fun EasyPostOrder.findDuplicatedRateFailures(carrier: String): Set<MultiParcelValidationReason> {
    val reasons = mutableSetOf<MultiParcelValidationReason>()
    val ratesForCarrier = shipments.map { shipment ->
        shipment.selected_rate?.takeIf { it.carrier == carrier }
    }
    if (ratesForCarrier.any { it == null }) {
        reasons += MultiParcelValidationReason.DUPLICATED_RATE_MISSING_ON_SHIPMENT
    }
    val distinctValues = ratesForCarrier.mapNotNull { it?.rate }.distinct()
    if (distinctValues.size > 1) {
        reasons += MultiParcelValidationReason.DUPLICATED_RATES_NOT_EQUAL
    }
    return reasons
}

private fun EasyPostOrder.findFirstShipmentOnlyRateFailures(carrier: String): Set<MultiParcelValidationReason> {
    val reasons = mutableSetOf<MultiParcelValidationReason>()
    val firstShipmentRate = shipments.first().selected_rate
    if (firstShipmentRate == null || firstShipmentRate.carrier != carrier) {
        reasons += MultiParcelValidationReason.FIRST_SHIPMENT_MISSING_SELECTED_RATE
    }
    val nonFirstHasRate = shipments.drop(1).any { shipment ->
        val rate = shipment.selected_rate ?: return@any false
        if (rate.carrier != carrier) return@any false
        val cents = Money.toCents(rate.rate) ?: return@any false
        cents > MISSING_SELECTED_RATE_MAX_CENTS
    }
    if (nonFirstHasRate) {
        reasons += MultiParcelValidationReason.NON_FIRST_SHIPMENT_HAS_SELECTED_RATE
    }
    return reasons
}

private fun EasyPostOrder.requiresCustomsInfo(): Boolean {
    val resolvedFromAddress = fromAddress ?: shipments.firstOrNull()?.from_address
    val resolvedToAddress = toAddress ?: shipments.firstOrNull()?.to_address
    val fromCountry = getCountryForCustomsInfoRequirement(resolvedFromAddress?.country)
    val toCountry = getCountryForCustomsInfoRequirement(resolvedToAddress?.country)

    if (isUsPuertoRicoCorridor(fromCountry, toCountry)) {
        return false
    }

    return fromCountry != null &&
        toCountry != null &&
        getCustomsInfoRequirementForShippingDestination(
            fromCountry = fromCountry,
            fromPostalCode = resolvedFromAddress?.zip,
            toCountry = toCountry,
            toPostalCode = resolvedToAddress?.zip,
        ) is CustomsInfoRequirement.Required
}

private fun isUsPuertoRicoCorridor(fromCountry: Country?, toCountry: Country?): Boolean {
    if (fromCountry == null || toCountry == null) return false
    if (fromCountry == toCountry) return false
    val usAndPuertoRico = setOf(Country.USA, Country.PRI)
    return fromCountry in usAndPuertoRico && toCountry in usAndPuertoRico
}

private fun getCountryForCustomsInfoRequirement(countryCode: String?): Country? {
    return if (countryCode == CANARY_ISLANDS_COUNTRY_CODE) {
        Country.ESP
    } else {
        Country.fromIsoCode(countryCode)
    }
}
