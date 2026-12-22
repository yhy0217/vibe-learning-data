package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.shop_integration.faire.brand.sync.variant_import.metrics.VariantImportPartialImportMetric
import com.faire.shop_integration.faire.brand.sync.variant_import.metrics.VariantImportPartialImportMetric.StopReason
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class VariantImportPartialImportRecorderTest {
    @ParameterizedTest
    @EnumSource(StopReason::class)
    fun `when a later batch stops the import, counts a partial import by stop reason`(stopReason: StopReason) {
        val recorded = VariantImportPartialImportRecorder.recordIfPartial(
            appliedBatchCount = 1,
            batchCount = 3,
            stopReason = stopReason,
        )

        assertThat(recorded).isTrue()
        assertThatMetric(VariantImportPartialImportMetric)
            .withLabels(VariantImportPartialImportMetric.Labels.STOP_REASON withValue stopReason)
            .hasCountOf(1)
    }

    @Test
    fun `when the first batch stops the import, records nothing`() {
        val recorded = VariantImportPartialImportRecorder.recordIfPartial(
            appliedBatchCount = 0,
            batchCount = 3,
            stopReason = StopReason.ERROR,
        )

        assertThat(recorded).isFalse()
        assertThatMetric(VariantImportPartialImportMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `when every batch was applied, records nothing`() {
        val recorded = VariantImportPartialImportRecorder.recordIfPartial(
            appliedBatchCount = 3,
            batchCount = 3,
            stopReason = StopReason.EXCEPTION,
        )

        assertThat(recorded).isFalse()
        assertThatMetric(VariantImportPartialImportMetric).withAnyLabels().recordedNoMetrics()
    }
}
