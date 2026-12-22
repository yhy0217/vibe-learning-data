package com.faire.shop_integration.converters

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.shop_integration.converters.ShopifyOutOfStockPolicyResolutionMetric.Labels
import com.faire.shop_integration.converters.ShopifyOutOfStockPolicyResolutionMetric.Outcome
import com.faire.shop_integration.converters.ShopifyOutOfStockPolicyResolutionMetric.Path
import com.faire.shop_integration.converters.ShopifyProductOutOfStockPolicyResolver.VariantAgreement
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private val BRAND_TOKEN = "b_test".toToken<BRAND>()

@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
@ExtendWith(TestMetricsExtension::class)
internal class ShopifyOutOfStockPolicyResolutionRecorderTest {
    @Test
    fun `records a continue outcome when every variant continues selling`() {
        val sellsWhenOutOfStock = resolveAndRecord(path = Path.PUSH, optionSellsWhenOutOfStock = listOf(true, true))

        assertThat(sellsWhenOutOfStock).isTrue()
        assertThatMetric(ShopifyOutOfStockPolicyResolutionMetric)
            .withLabels(
                Labels.PATH withValue Path.PUSH,
                Labels.OUTCOME withValue Outcome.CONTINUE,
                Labels.VARIANT_AGREEMENT withValue VariantAgreement.AGREE,
                Labels.HAS_UNKNOWN_POLICY withValue false,
            )
            .hasCountOf(1)
    }

    @Test
    fun `records a deny outcome with disagreeing variants and an unknown policy`() {
        val sellsWhenOutOfStock = resolveAndRecord(
            path = Path.CREATE,
            optionSellsWhenOutOfStock = listOf(true, false, null),
        )

        assertThat(sellsWhenOutOfStock).isFalse()
        assertThatMetric(ShopifyOutOfStockPolicyResolutionMetric)
            .withLabels(
                Labels.PATH withValue Path.CREATE,
                Labels.OUTCOME withValue Outcome.DENY,
                Labels.VARIANT_AGREEMENT withValue VariantAgreement.DISAGREE,
                Labels.HAS_UNKNOWN_POLICY withValue true,
            )
            .hasCountOf(1)
    }

    @Test
    fun `records a deny outcome when there are no variants`() {
        val sellsWhenOutOfStock = resolveAndRecord(path = Path.PUSH, optionSellsWhenOutOfStock = listOf())

        assertThat(sellsWhenOutOfStock).isFalse()
        assertThatMetric(ShopifyOutOfStockPolicyResolutionMetric)
            .withLabels(
                Labels.PATH withValue Path.PUSH,
                Labels.OUTCOME withValue Outcome.DENY,
                Labels.VARIANT_AGREEMENT withValue VariantAgreement.NO_VARIANTS,
                Labels.HAS_UNKNOWN_POLICY withValue false,
            )
            .hasCountOf(1)
    }

    private fun resolveAndRecord(path: Path, optionSellsWhenOutOfStock: List<Boolean?>): Boolean {
        val resolution = OutOfStockPolicyResolution(
            brandToken = BRAND_TOKEN,
            productIdentifier = "pos product 1",
            optionSellsWhenOutOfStock = optionSellsWhenOutOfStock,
        )
        ShopifyOutOfStockPolicyResolutionRecorder.recordOutOfStockPolicyResolution(path, resolution)
        return resolution.allowSalesWhenOutOfStock
    }
}
