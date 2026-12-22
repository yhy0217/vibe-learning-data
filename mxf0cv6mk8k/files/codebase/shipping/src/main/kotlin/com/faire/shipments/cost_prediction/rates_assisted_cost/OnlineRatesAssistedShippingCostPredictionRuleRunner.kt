package com.faire.shipments.cost_prediction.rates_assisted_cost

import com.faire.proto.admin.ReviewQueue
import com.faire.proto.admin.RuleResult
import com.faire.risk.RuleRunner
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.atomic.AtomicInteger

/**
 * In this rule runner, we are consuming the shippingCostRuleRunner rules and the rateBased results to serve a final
 * shipping cost estimate. This is designed to run synchronously in the checkout request.
 */
@Singleton
internal class OnlineRatesAssistedShippingCostPredictionRuleRunner @Inject constructor(
    @OnlineRatesAssistedShippingCostPredictionRule private val ratesAssistedShippingCostPredictionRules:
    Set<@JvmSuppressWildcards RatesAssistedShippingCostPredictionRule>,
    private val onlineVirtualPackerModelResolver: OnlineVirtualPackerModelResolver,
) : RuleRunner<RatesAssistedShippingCostPredictionRuleParameter, List<RuleResult>>() {
    override fun run(parameter: RatesAssistedShippingCostPredictionRuleParameter, runId: String): List<RuleResult> {
        val allResults = parameter.baseShippingCostRuleResults.toMutableList()
        val maxDecision = AtomicInteger(-1)

        runAllRules(
            rules = ratesAssistedShippingCostPredictionRules,
            parameter = parameter,
            runId = runId,
            allResults = allResults,
            maxDecision = maxDecision,
            reviewQueue = ReviewQueue.EASY_POST_SHIPPING_QUEUE,
        )
        runModels(
            parameter,
            ReviewQueue.EASY_POST_SHIPPING_QUEUE,
            runId,
            AtomicInteger(-1),
            allResults,
            models = onlineVirtualPackerModelResolver.modelsForServedPacking(parameter.retailerToken),
        )

        return allResults
    }
}
