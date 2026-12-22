package com.faire.shipments.cost_prediction.rates_assisted_cost.rates_assisted_shipping_cost_rules

import com.faire.persistence.MigratingEntityRouter
import com.faire.shipments.EasyPostPacking
import com.faire.shipments.addresses.ShippingAddressService
import com.faire.shipments.cost_prediction.rates_assisted_cost.OnlineRatesAssistedShippingCostPredictionRule
import com.faire.shipments.cost_prediction.rates_assisted_cost.OnlineVirtualPackerModelResolver
import com.faire.shipments.cost_prediction.rates_assisted_cost.RatesAssistedShippingCostPredictionRuleParameter
import com.faire.shipments.service.ShipmentService
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@OnlineRatesAssistedShippingCostPredictionRule
internal class OnlineModelEasyPostRatesRule @Inject constructor(
    shipmentService: ShipmentService,
    shippingAddressService: ShippingAddressService,
    shipWithFaireService: ShipWithFaireService,
    shippingRatesToRulesMapper: ShippingRatesToRulesMapper,
    migratingEntityRouter: MigratingEntityRouter,
    private val onlineVirtualPackerModelResolver: OnlineVirtualPackerModelResolver,
) : ModelEasyPostRatesRule(
    shipmentService,
    shippingAddressService,
    shipWithFaireService,
    shippingRatesToRulesMapper,
    migratingEntityRouter,
) {

    override fun getPackings(
        parameter: RatesAssistedShippingCostPredictionRuleParameter,
    ): List<EasyPostPacking> {
        return listOf(onlineVirtualPackerModelResolver.servedPacking(parameter.retailerToken))
    }
}
