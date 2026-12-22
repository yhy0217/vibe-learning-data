package com.faire.shipments.cost_prediction.rates_assisted_cost

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.proto.data.RuleRunnerModelConfiguration
import com.faire.risk.RiskSetting
import com.faire.risk.getModelConfigurations
import com.faire.settings.Settings
import com.faire.settings.definitions.ConfigurationSetting
import com.faire.settings.types.ModelConfiguration
import com.faire.shipments.CoreShipmentShippingEstimatesSetting.VIRTUAL_PACKER_SHIPPING_COST_MODEL
import com.faire.shipments.EasyPostPacking
import com.faire.shipments.VirtualPackerShippingCostModelArtifacts
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class OnlineVirtualPackerModelResolver @Inject internal constructor(
    private val settings: Settings,
) {
    fun servedModelFilenamePrefix(retailerToken: Token<RETAILER>): String {
        return settings.get(retailerToken, VIRTUAL_PACKER_SHIPPING_COST_MODEL)
    }

    fun servedPacking(retailerToken: Token<RETAILER>): EasyPostPacking {
        return packingFor(servedModelFilenamePrefix(retailerToken))
    }

    fun asyncPacking(): EasyPostPacking? {
        return EasyPostPacking.async.takeIf { modelsForAsyncPacking().any() }
    }

    fun modelsForServedPacking(retailerToken: Token<RETAILER>): List<ModelConfiguration> {
        return modelsMatchingPacking(
            setting = RiskSetting.EASY_POST_SHIPPING_MODELS,
            packing = servedPacking(retailerToken),
        )
    }

    fun modelsForAsyncPacking(): List<ModelConfiguration> {
        return modelsMatchingPacking(
            setting = RiskSetting.EASY_POST_ASYNC_SHIPPING_MODELS,
            packing = EasyPostPacking.async,
        )
    }

    private fun modelsMatchingPacking(
        setting: ConfigurationSetting<List<RuleRunnerModelConfiguration>, Unit>,
        packing: EasyPostPacking,
    ): List<ModelConfiguration> {
        return settings.getModelConfigurations(setting).filter { packingFor(it.modelFileName) == packing }
    }

    private fun packingFor(modelFilenamePrefix: String): EasyPostPacking {
        return VirtualPackerShippingCostModelArtifacts.packingForFileNamePrefix(modelFilenamePrefix)
    }
}
