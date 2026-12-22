package com.faire.shipments.cost_prediction.rates_assisted_cost

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.proto.admin.RuleResult
import com.faire.proto.data.Address
import com.faire.proto.data.Features
import com.faire.risk.RuleParameter
import com.faire.search.ranking.features.FeatureIdentifier
import com.faire.shipments.cost_prediction.BrandContactInfo
import com.faire.shipments.cost_prediction.RetailerContactInfo
import com.faire.shipments.cost_prediction.ShippingCostEstimator
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

/**
 * Parameter to pass onto the runner that aggregates information from the shippingCostRuleRunner and easyPostRates to
 * return a shipping cost estimate
 */
internal class RatesAssistedShippingCostPredictionRuleParameter(
    val parentToken: String,
    val token: String,
    val retailerToken: Token<RETAILER>,
    private val predictionTime: DateTime,
    val baseShippingCostRuleResults: List<RuleResult>,
    val origin: Address?,
    val destination: Address?,
    val productOptionShippingInfoList: List<ShippingCostEstimator.ProductOptionShippingInfo>? = null,
    val brandToken: Token<BRAND>,
    val productOptionFeatures: Map<FeatureIdentifier, Features?>?,
    val brandCurrency: CurrencyUnit,
    val isInternal: Boolean,
    val brandContactInfo: BrandContactInfo? = null,
    val retailerContactInfo: RetailerContactInfo? = null,
) : RuleParameter {

    override fun parentToken(): String = parentToken
    override fun token(): String = token
    override fun now(): DateTime = predictionTime
}
