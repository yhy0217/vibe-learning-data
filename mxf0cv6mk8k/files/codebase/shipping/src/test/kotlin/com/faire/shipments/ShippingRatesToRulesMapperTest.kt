package com.faire.shipments

import com.faire.common.mapNotNullToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.admin.RuleResult
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.ShippingRate
import com.faire.shipments.cost_prediction.rates_assisted_cost.RatesAssistedShippingCostPredictionRuleParameter
import com.faire.shipments.cost_prediction.rates_assisted_cost.rates_assisted_shipping_cost_rules.ShippingRatesToRulesMapper
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class ShippingRatesToRulesMapperTest {

    private val mapper = ShippingRatesToRulesMapper()

    private val parameter = mockk<RatesAssistedShippingCostPredictionRuleParameter> {
        every { baseShippingCostRuleResults } returns listOf()
    }

    private fun rate(
        carrier: String,
        service: String,
        cost: Long = 0,
        faireCost: Long = 0,
        listCost: Long = 0,
        retailCost: Long = 0,
    ): ShippingRate = ShippingRate(
        carrierName = carrier,
        serviceName = service,
        cost = moneyOf(cost, CurrencyUnit.USD),
        faireCost = moneyOf(faireCost, CurrencyUnit.USD),
        listCost = moneyOf(listCost, CurrencyUnit.USD),
        retailCost = moneyOf(retailCost, CurrencyUnit.USD),
    )

    private fun invoke(rates: List<ShippingRate>, prefix: String = "v4_"): List<RuleResult> {
        val results = mutableListOf<RuleResult>()
        mapper.addRuleResultsForSingleResponseSet(
            easyPostResponseRates = rates,
            parameter = parameter,
            results = results,
            responsePrefix = prefix,
        )
        return results
    }

    @Test
    fun `emits individual per-carrier-service feature for every rate regardless of carrier`() {
        val results = invoke(
            listOf(
                rate("USPS", "Priority"),
                rate("FedEx", "FEDEX_GROUND"),
                rate("DHL_EXPRESS", "ExpressWorldwide"),
                rate("SOME_NEW_CARRIER", "CUSTOM_SERVICE"),
            ),
        )

        val featureNames = results.mapNotNullToSet { it.featureName }
        assertThat(featureNames).contains(
            "v4_adjusted_usps_priority_rate",
            "v4_adjusted_fedex_fedex_ground_rate",
            "v4_adjusted_dhl_express_expressworldwide_rate",
            "v4_adjusted_some_new_carrier_custom_service_rate",
            "v4_faire_usps_priority_rate",
            "v4_faire_fedex_fedex_ground_rate",
        )
    }

    @Test
    fun `aggregate min-max reflects all rates including non-standard carriers`() {
        val results = invoke(
            listOf(
                rate("USPS", "Priority", cost = 10_00),
                rate("FedEx", "FEDEX_GROUND", cost = 5_00),
                rate("CARRIER_X", "UNKNOWN_SERVICE", cost = 1_00),
            ),
        )

        val byName = results.associateBy { it.featureName }
        assertThat(byName["v4_adjusted_min_rate"]?.featureValue).isEqualTo(1_00.0)
        assertThat(byName["v4_adjusted_max_rate"]?.featureValue).isEqualTo(10_00.0)
    }

    @Test
    fun `does not emit selected-carriers features`() {
        val results = invoke(
            listOf(
                rate("USPS", "Priority", cost = 10_00),
                rate("UPS", "Ground", cost = 5_00),
                rate("FedEx", "FEDEX_GROUND", cost = 8_00),
            ),
        )

        assertThat(results.mapNotNull { it.featureName })
            .describedAs("selected_carriers_* features must not be emitted (removed in Phase 1e)")
            .noneMatch { it.contains("selected_carriers") }
    }

    @Test
    fun `response prefix is applied to all emitted feature names`() {
        val results = invoke(
            listOf(rate("USPS", "Priority", cost = 5_00)),
            prefix = "v5_",
        )

        val featureNames = results.mapNotNullToSet { it.featureName }
        assertThat(featureNames).allMatch { it.startsWith("v5_") || it == "min_delivery_duration_days" || it == "max_delivery_duration_days" }
        assertThat(featureNames).contains("v5_adjusted_usps_priority_rate", "v5_adjusted_min_rate")
    }
}
