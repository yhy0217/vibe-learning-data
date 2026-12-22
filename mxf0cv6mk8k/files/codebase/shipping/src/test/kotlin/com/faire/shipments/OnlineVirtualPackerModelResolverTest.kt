package com.faire.shipments

import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.admin.ReviewQueue.EASY_POST_SHIPPING_QUEUE
import com.faire.proto.data.RuleRunnerModelConfiguration
import com.faire.proto.machine_learning.XGBoostModelConfig
import com.faire.risk.RiskSetting
import com.faire.settings.Settings
import com.faire.shipments.CoreShipmentShippingEstimatesSetting.VIRTUAL_PACKER_SHIPPING_COST_MODEL
import com.faire.shipments.cost_prediction.rates_assisted_cost.OnlineVirtualPackerModelResolver
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class OnlineVirtualPackerModelResolverTest {
    private val retailerToken = "r_test".toToken<RETAILER>()
    private val shadowPrefix = "virtual_packer_shipping_cost_retrain_fsl_only_fixture"
    private val settings: Settings = mockk {
        every { get(RiskSetting.EASY_POST_SHIPPING_MODELS) } returns listOf(
            modelConfig(VirtualPackerShippingCostModels.live.modelFilenamePrefix),
        )
        every { get(RiskSetting.EASY_POST_ASYNC_SHIPPING_MODELS) } returns listOf()
    }
    private val resolver = OnlineVirtualPackerModelResolver(settings)

    @Test
    fun `serving the live v5 model packs v5 and scores the v5 models on the list`() {
        serve(VirtualPackerShippingCostModels.live.modelFilenamePrefix)

        assertThat(resolver.servedModelFilenamePrefix(retailerToken))
            .isEqualTo(VirtualPackerShippingCostModels.live.modelFilenamePrefix)
        assertThat(resolver.servedPacking(retailerToken)).isSameAs(EasyPostPacking.V5)
        assertThat(resolver.modelsForServedPacking(retailerToken).map { it.modelFileName })
            .containsExactly(VirtualPackerShippingCostModels.live.modelFilenamePrefix)
    }

    @Test
    fun `fsl queue prefix not in the compiled registry packs live and is scored`() {
        serve(VirtualPackerShippingCostModels.live.modelFilenamePrefix)
        queue(VirtualPackerShippingCostModels.live.modelFilenamePrefix, shadowPrefix)

        assertThat(resolver.modelsForServedPacking(retailerToken).map { it.modelFileName })
            .containsExactly(VirtualPackerShippingCostModels.live.modelFilenamePrefix, shadowPrefix)
    }

    @Test
    fun `fsl serve setting for an unregistered prefix packs live and scores the live-packing list`() {
        serve(shadowPrefix)
        queue(VirtualPackerShippingCostModels.live.modelFilenamePrefix, shadowPrefix)

        assertThat(resolver.servedModelFilenamePrefix(retailerToken)).isEqualTo(shadowPrefix)
        assertThat(resolver.servedPacking(retailerToken)).isSameAs(EasyPostPacking.V5)
        assertThat(resolver.modelsForServedPacking(retailerToken).map { it.modelFileName })
            .containsExactly(VirtualPackerShippingCostModels.live.modelFilenamePrefix, shadowPrefix)
    }

    @Test
    fun `fsl async queue prefix is scored with the async packing`() {
        every { settings.get(RiskSetting.EASY_POST_ASYNC_SHIPPING_MODELS) } returns listOf(modelConfig(shadowPrefix))

        assertThat(resolver.asyncPacking()).isSameAs(EasyPostPacking.async)
        assertThat(resolver.modelsForAsyncPacking().map { it.modelFileName })
            .containsExactly(shadowPrefix)
    }

    @Test
    fun `empty fsl async queue yields no async packing`() {
        assertThat(resolver.asyncPacking()).isNull()
        assertThat(resolver.modelsForAsyncPacking()).isEmpty()
    }

    private fun serve(modelFilenamePrefix: String) {
        every { settings.get(retailerToken, VIRTUAL_PACKER_SHIPPING_COST_MODEL) } returns modelFilenamePrefix
    }

    private fun queue(vararg modelFilenamePrefixes: String) {
        every { settings.get(RiskSetting.EASY_POST_SHIPPING_MODELS) } returns
            modelFilenamePrefixes.map { modelConfig(it) }
    }

    private fun modelConfig(modelFilenamePrefix: String): RuleRunnerModelConfiguration = RuleRunnerModelConfiguration(
        queue = EASY_POST_SHIPPING_QUEUE,
        xgBoostModelConfig = XGBoostModelConfig(modelFilenamePrefix = modelFilenamePrefix),
    )
}
