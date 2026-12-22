package com.faire.shipments.cost_prediction.rates_assisted_cost.rates_assisted_shipping_cost_rules

import com.faire.proto.admin.RuleResult
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShippingRate
import com.faire.risk.common.RuleResults
import com.faire.shipments.cost_prediction.rates_assisted_cost.RatesAssistedShippingCostPredictionRuleParameter
import jakarta.inject.Inject

/** Mapping EasyPost rates to rule results. */
internal class ShippingRatesToRulesMapper @Inject constructor() {
    fun addRuleResultsForSingleResponseSet(
        easyPostResponseRates: List<ShippingRate>,
        parameter: RatesAssistedShippingCostPredictionRuleParameter,
        results: MutableList<RuleResult>,
        responsePrefix: String,
    ) {
        val adjustedRateResults = easyPostResponseRates.map { fetchRateResults(it, "adjusted", it.cost) }
        val faireRatesResults = easyPostResponseRates.map { fetchRateResults(it, "faire", it.faireCost) }
        val listRateResults = easyPostResponseRates.map { fetchRateResults(it, "list", it.listCost) }
        val retailRateResults = easyPostResponseRates.map { fetchRateResults(it, "retail", it.retailCost) }

        val minAdjustedRateResult = getMinRateResult("adjusted", easyPostResponseRates.map { it.cost?.amountCents })
        val maxAdjustedRateResult = getMaxRateResult("adjusted", easyPostResponseRates.map { it.cost?.amountCents })
        val minFaireRateResult = getMinRateResult("faire", easyPostResponseRates.map { it.faireCost?.amountCents })
        val maxFairedRateResult = getMaxRateResult("faire", easyPostResponseRates.map { it.faireCost?.amountCents })
        val minListRateResult = getMinRateResult("list", easyPostResponseRates.map { it.listCost?.amountCents })
        val maxListRateResult = getMaxRateResult("list", easyPostResponseRates.map { it.listCost?.amountCents })
        val minRetailRateResult = getMinRateResult("retail", easyPostResponseRates.map { it.retailCost?.amountCents })
        val maxRetailRateResult = getMaxRateResult("retail", easyPostResponseRates.map { it.retailCost?.amountCents })

        val minAdjustedRatePlusHandlingFeesResult = addHandlingFee(minAdjustedRateResult, parameter)

        val deliveryDates = easyPostResponseRates.map { it.estimatedDuration?.fromDays }
        val minDeliveryDurationDays = deliveryDates.filterNotNull().minOrNull()
        val maxDeliveryDurationDays = deliveryDates.filterNotNull().maxOrNull()

        results += withPrefixToResultNames(
            responsePrefix,
            adjustedRateResults + faireRatesResults + listRateResults + retailRateResults + listOf(
                minAdjustedRateResult,
                maxAdjustedRateResult,
                minFaireRateResult,
                maxFairedRateResult,
                minListRateResult,
                maxListRateResult,
                minRetailRateResult,
                maxRetailRateResult,
                minAdjustedRatePlusHandlingFeesResult,
            ),
        )
        results += listOf(
            RuleResults.result("min_delivery_duration_days", minDeliveryDurationDays),
            RuleResults.result("max_delivery_duration_days", maxDeliveryDurationDays),
        )
    }

    private fun fetchRateResults(rate: ShippingRate, rateTypePrefix: String, costCents: FaireMoney?): RuleResult {
        return RuleResults.result(rateTypePrefix + '_' + getCarrierServiceRateName(rate), costCents?.amountCents)
    }

    private fun getCarrierServiceRateName(rate: ShippingRate): String {
        if (rate.carrierName == null && rate.serviceName == null) return "rate"
        return (rate.carrierName ?: "").lowercase() + '_' + (rate.serviceName ?: "").lowercase() + "_rate"
    }

    private fun getMinRateResult(prefix: String, rates: List<Long?>): RuleResult {
        return RuleResults.result(prefix + "_min_rate", rates.filterNotNull().minOrNull()?.toDouble())
    }

    private fun addHandlingFee(ruleResult: RuleResult, parameter: RatesAssistedShippingCostPredictionRuleParameter):
        RuleResult {
        val handlingFee = parameter.baseShippingCostRuleResults
            .firstOrNull { it.featureName == "brand_past_10_swf_bos_avg_handling_fees" }?.featureValue
        val rateVal = ruleResult.featureValue
        val combinedValue = if (rateVal != null && handlingFee != null) {
            rateVal + handlingFee
        } else {
            null
        }
        return RuleResults.result(ruleResult.featureName + "_plus_handling_fees", combinedValue)
    }

    private fun getMaxRateResult(prefix: String, rates: List<Long?>): RuleResult {
        return RuleResults.result(prefix + "_max_rate", rates.filterNotNull().maxOrNull()?.toDouble())
    }

    private fun withPrefixToResultNames(prefix: String, results: List<RuleResult>): List<RuleResult> {
        return results.map { result ->
            RuleResults.result(
                featureName = if (result.featureName != null) {
                    prefix + result.featureName
                } else {
                    ""
                },
                value = result.featureValue,
            )
        }
    }
}
