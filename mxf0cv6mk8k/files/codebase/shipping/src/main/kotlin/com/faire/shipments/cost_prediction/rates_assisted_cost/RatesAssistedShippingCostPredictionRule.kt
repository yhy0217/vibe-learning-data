package com.faire.shipments.cost_prediction.rates_assisted_cost

import com.faire.risk.Rule
import jakarta.inject.Qualifier

/**
 * Rules that generate shipping cost estimate utilizing shipping rates fetched by carriers
 */
internal abstract class RatesAssistedShippingCostPredictionRule :
    Rule<RatesAssistedShippingCostPredictionRuleParameter>()

/** RatesAssistedShippingCostPredictionRules to be run synchronously */
@Retention(AnnotationRetention.RUNTIME)
@Qualifier
internal annotation class OnlineRatesAssistedShippingCostPredictionRule

/** RatesAssistedShippingCostPredictionRules to be run asynchronously  */
@Retention(AnnotationRetention.RUNTIME)
@Qualifier
internal annotation class OfflineRatesAssistedShippingCostPredictionRule
