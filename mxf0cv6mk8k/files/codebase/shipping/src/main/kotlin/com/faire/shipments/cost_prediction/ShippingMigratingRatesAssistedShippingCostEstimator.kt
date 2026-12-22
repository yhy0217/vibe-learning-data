package com.faire.shipments.cost_prediction

import com.faire.core.cache.WireAdapter
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.proto.admin.RuleResult
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.risk.RuleRunner
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipments.cost_prediction.rate_based_estimates.RatesAssistedShippingCostEstimator
import com.faire.shipments.cost_prediction.rates_assisted_cost.OfflineRatesAssistedShippingCostPredictionRuleRunner
import com.faire.shipments.cost_prediction.rates_assisted_cost.OnlineRatesAssistedShippingCostPredictionRuleRunner
import com.faire.shipments.cost_prediction.rates_assisted_cost.OnlineVirtualPackerModelResolver
import com.faire.shipments.cost_prediction.rates_assisted_cost.RatesAssistedShippingCostPredictionRuleParameter
import com.faire.shipments.cost_prediction.rates_assisted_cost.rates_assisted_shipping_cost_rules.ModelEasyPostRatesRule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import kotlin.math.roundToLong

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
internal class ShippingMigratingRatesAssistedShippingCostEstimator @Inject internal constructor(
    private val offlineRatesAssistedShippingCostPredictionRuleRunner:
    OfflineRatesAssistedShippingCostPredictionRuleRunner,
    private val onlineRatesAssistedShippingCostPredictionRuleRunner:
    OnlineRatesAssistedShippingCostPredictionRuleRunner,
    private val onlineVirtualPackerModelResolver: OnlineVirtualPackerModelResolver,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : RatesAssistedShippingCostEstimator {
    override fun estimate(
        parameter: ShippingCostPredictionRuleParameterV2,
        baseShippingCostRuleResults: List<RuleResult>,
        online: Boolean,
    ): FaireMoney? {
        val (origin, destination) = resolveAddresses(parameter, online)
        val brandCurrency = parameter.brandCurrency
        val isInternal = parameter.isInternal
        if (origin == null || destination == null || brandCurrency == null || isInternal == null) {
            val metadata = mapOf(
                "brandToken" to parameter.brandToken.id,
                "retailerToken" to parameter.retailerToken.id,
                "originMissing" to (origin == null),
                "destinationMissing" to (destination == null),
                "brandCurrencyMissing" to (brandCurrency == null),
                "isInternalMissing" to (isInternal == null),
            )
            val expectedAsyncAddressMiss = !online &&
                (origin == null || destination == null) &&
                brandCurrency != null &&
                isInternal != null
            if (expectedAsyncAddressMiss) {
                logger.info(
                    "Skipping rates-assisted estimate: address not found on replica",
                    metadata = metadata,
                )
            } else {
                logger.warn(
                    "Skipping rates-assisted estimate: parameter missing required field",
                    metadata = metadata,
                )
            }
            return null
        }

        val ruleParameter = RatesAssistedShippingCostPredictionRuleParameter(
            parentToken = parameter.parentToken(),
            token = parameter.token(),
            predictionTime = parameter.now(),
            baseShippingCostRuleResults = baseShippingCostRuleResults,
            retailerToken = parameter.retailerToken,
            origin = origin,
            destination = destination,
            productOptionShippingInfoList = parameter.orderItemsInfo,
            brandToken = parameter.brandToken,
            productOptionFeatures = parameter.productOptionFeatures,
            brandCurrency = brandCurrency,
            isInternal = isInternal,
            brandContactInfo = parameter.brandContactInfo,
            retailerContactInfo = parameter.retailerContactInfo,
        )

        val runId = if (online) RuleRunner.ONLINE_RUN_ID else RuleRunner.ASYNC_RUN_ID

        val ruleRunner = if (online) {
            onlineRatesAssistedShippingCostPredictionRuleRunner
        } else {
            offlineRatesAssistedShippingCostPredictionRuleRunner
        }

        val ruleResults = ruleRunner.run(
            parameter = ruleParameter,
            runId = runId,
        )

        val failedRuleResultFeatures = ModelEasyPostRatesRule.failedRulesSet.map { it.featureName }
        if (ruleResults.any { it.featureName in failedRuleResultFeatures }) {
            return null
        }

        val virtualPackerModelPrefix =
            onlineVirtualPackerModelResolver.servedModelFilenamePrefix(parameter.retailerToken)
        val estimatedCostCents = ruleResults.firstOrNull {
            it.featureName == virtualPackerModelPrefix
        }?.featureValue?.roundToLong()

        return estimatedCostCents?.let {
            moneyOf(it, CurrencyUnit.USD)
        }
    }

    /**
     * Online estimates run inside the checkout request and must not add database reads, so they use only what the
     * request already carries. Async estimates reconstruct the parameter from a job that holds tokens rather than
     * addresses, so they load the street-bearing rows the rate models require.
     */
    private fun resolveAddresses(
        parameter: ShippingCostPredictionRuleParameterV2,
        online: Boolean,
    ): ResolvedShippingCostAddresses {
        if (online) {
            return ResolvedShippingCostAddresses(
                origin = parameter.originAddress,
                destination = parameter.destinationAddress ?: parameter.shippingAddress?.toAddress(),
            )
        }
        if (parameter.originAddress != null && parameter.destinationAddress != null) {
            return ResolvedShippingCostAddresses(
                origin = parameter.originAddress,
                destination = parameter.destinationAddress,
            )
        }
        return transactor.callReplicaReadOnly { session ->
            val origin = parameter.originAddress ?: parameter.originAddressToken
                ?.let { ShippingAddressQueries.findByTokenOrNull(session, it) }
                ?.let { wireAdapter.toWire(it) }
            val destination = parameter.destinationAddress ?: parameter.shippingAddress?.token
                ?.let { ShippingAddressQueries.findByTokenOrNull(session, it) }
                ?.let { wireAdapter.toWire(it) }
            ResolvedShippingCostAddresses(origin, destination)
        }
    }
}

private data class ResolvedShippingCostAddresses(
    val origin: Address?,
    val destination: Address?,
)
