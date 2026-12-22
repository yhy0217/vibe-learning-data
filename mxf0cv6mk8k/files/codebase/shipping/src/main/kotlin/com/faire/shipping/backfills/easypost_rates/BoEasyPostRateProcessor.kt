package com.faire.shipping.backfills.easypost_rates

import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.proto.admin.RuleResult
import com.faire.proto.data.ShippingApiVendor
import com.faire.risk.common.RuleResults
import com.faire.shipments.EasyPostPacking
import com.faire.shipments.addresses.ShippingAddressService
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipments.cost_prediction.rates_assisted_cost.RatesAssistedShippingCostPredictionRuleParameter
import com.faire.shipments.cost_prediction.rates_assisted_cost.rates_assisted_shipping_cost_rules.ShippingRatesToRulesMapper
import com.faire.shipments.rates.GetSwfRatesForReportingRequest
import com.faire.shipments.service.ShipmentService
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import jakarta.inject.Inject
import org.joda.money.CurrencyUnit

private const val HANDLING_FEE_FEATURE_NAME = "brand_past_10_swf_bos_avg_handling_fees"

internal class BoEasyPostRateProcessor @Inject constructor(
    private val clock: Clock,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val shippingAddressService: ShippingAddressService,
    private val shipWithFaireService: ShipWithFaireService,
    private val shipmentService: ShipmentService,
    private val shippingRatesToRulesMapper: ShippingRatesToRulesMapper,
) {
    fun process(row: BoEasyPostRateRequestRow): BoEasyPostRateResultRow = try {
        validate(row)
        BoEasyPostRateResultRow(boToken = row.boToken!!, status = BoEasyPostRateFailure.OK, features = rate(row))
    } catch (e: Exception) {
        BoEasyPostRateResultRow(
            boToken = row.boToken.orEmpty(),
            status = BoEasyPostRateFailure.status(e),
            reason = e.javaClass.simpleName,
            errorMessage = e.message,
        )
    }

    fun validate(row: BoEasyPostRateRequestRow) {
        require(row.boToken?.isValidTokenOf(BRAND_ORDER) == true) { "bo_token must be a valid brand order token" }
        require(row.brandToken?.isValidTokenOf(BRAND) == true) { "brand_token must be a valid brand token" }
        require(row.retailerToken?.isValidTokenOf(RETAILER) == true) {
            "retailer_token must be a valid retailer token"
        }
        require(row.shipFromAddressToken?.isValidTokenOf(ADDRESS) == true) {
            "ship_from_address_token must be a valid address token"
        }
        require(row.shippingAddressToken?.isValidTokenOf(ADDRESS) == true) {
            "shipping_address_token must be a valid address token"
        }
        require(row.brandCurrency?.let { runCatching { CurrencyUnit.of(it) }.isSuccess } == true) {
            "brand_currency must be a valid ISO-4217 currency code"
        }
        require(row.boWeightPredictionLb?.isFinite() == true) {
            "bo_weight_prediction_lb must be a finite number"
        }
        require(row.boVolumePredictionCubicInches?.isFinite() == true) {
            "bo_volume_prediction_cubic_inches must be a finite number"
        }
        require(row.boNumberOfParcelsPrediction?.isFinite() == true) {
            "bo_number_of_parcels_prediction must be a finite number"
        }
        require(row.handlingFeeCents == null || row.handlingFeeCents.isFinite()) {
            "handling_fee_cents must be a finite number when present"
        }
    }

    private fun rate(row: BoEasyPostRateRequestRow): Map<String, Double?> {
        val brandToken = row.brandToken!!.toToken<BRAND>()
        val retailerToken = row.retailerToken!!.toToken<RETAILER>()
        val brandCurrency = CurrencyUnit.of(row.brandCurrency!!)
        val shipFromAddressToken = row.shipFromAddressToken!!.toToken<ADDRESS>()
        val shippingAddressToken = row.shippingAddressToken!!.toToken<ADDRESS>()
        val (origin, destination) = transactor.callReplicaReadOnly { session ->
            val origin = ShippingAddressQueries.findByTokenOrNull(session, shipFromAddressToken)
                ?: error("Ship-from address not found")
            val destination = ShippingAddressQueries.findByTokenOrNull(session, shippingAddressToken)
                ?: error("Shipping address not found")
            wireAdapter.toWire(origin) to wireAdapter.toWire(destination)
        }
        val parcels = BoEasyPostRateParcelizer.toParcels(
            weightPredictionLb = row.boWeightPredictionLb!!,
            volumePredictionCubicInches = row.boVolumePredictionCubicInches!!,
            numberOfParcelsPrediction = row.boNumberOfParcelsPrediction!!,
        )
        val applicableCarriers = shipWithFaireService.getApplicableCarrierAccounts(
            apiVendor = ShippingApiVendor.EASYPOST,
            fromAddressToken = shipFromAddressToken,
            fromCountry = requireNotNull(origin.iso3CountryCode) { "Ship-from address has no ISO-3 country code" },
            toCountry = requireNotNull(destination.iso3CountryCode) {
                "Shipping address has no ISO-3 country code"
            },
            parcels = parcels,
        )
        require(applicableCarriers.isNotEmpty()) { "No applicable EasyPost carrier accounts" }

        val validatedAddresses = shippingAddressService.getValidatedAddresses(
            brandToken = brandToken,
            retailerToken = retailerToken,
            senderAddress = origin,
            recipientAddress = destination,
        )
        val rates = shipmentService.getShipWithFaireShippingRateEstimatesForCheckout(
            GetSwfRatesForReportingRequest(
                brandToken = brandToken,
                parcels = parcels,
                validatedAddresses = validatedAddresses,
                retailerToken = retailerToken,
                shouldFilter = false,
                brandCurrency = brandCurrency,
                isInternal = row.isInternal ?: false,
            ),
        ).rates
        require(rates.isNotEmpty()) { "EasyPost returned no rates" }

        val parameter = RatesAssistedShippingCostPredictionRuleParameter(
            parentToken = row.boToken!!,
            token = row.boToken,
            retailerToken = retailerToken,
            predictionTime = clock.currentDateTime(),
            baseShippingCostRuleResults = listOfNotNull(
                row.handlingFeeCents?.let { RuleResults.result(HANDLING_FEE_FEATURE_NAME, it) },
            ),
            origin = origin,
            destination = destination,
            brandToken = brandToken,
            productOptionFeatures = null,
            brandCurrency = brandCurrency,
            isInternal = row.isInternal ?: false,
        )
        val results = mutableListOf<RuleResult>()
        shippingRatesToRulesMapper.addRuleResultsForSingleResponseSet(
            easyPostResponseRates = rates,
            parameter = parameter,
            results = results,
            responsePrefix = EasyPostPacking.async.rateFeatureNamePrefix,
        )
        return results
            .mapNotNull { result -> result.featureName?.let { it to result.featureValue } }
            .toMap()
    }
}
