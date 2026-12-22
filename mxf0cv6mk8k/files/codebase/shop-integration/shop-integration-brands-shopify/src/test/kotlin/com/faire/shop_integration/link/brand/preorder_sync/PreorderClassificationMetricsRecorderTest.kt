package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.persistence.toId
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.PREORDERS)
internal class PreorderClassificationMetricsRecorderTest {
    @Test
    fun `counts variants by whether they are preorders`() {
        PreorderClassificationMetricsRecorder.record(
            selectedSignalSources = setOf(PreorderSignalSource.TITLE),
            classifications = listOf(
                classification(1L, PreorderSignalSource.TITLE),
                classification(2L, PreorderSignalSource.TITLE),
                classification(3L),
            ),
        )

        assertThatMetric(PreorderVariantClassificationMetric)
            .withLabels(
                PreorderVariantClassificationMetric.Labels.RESULT withValue
                    PreorderVariantClassificationMetric.Result.PREORDER,
            )
            .hasCountOf(2)
        assertThatMetric(PreorderVariantClassificationMetric)
            .withLabels(
                PreorderVariantClassificationMetric.Labels.RESULT withValue
                    PreorderVariantClassificationMetric.Result.NOT_PREORDER,
            )
            .hasCountOf(1)
    }

    @Test
    fun `counts every variant once per selected signal source by whether that source matched`() {
        PreorderClassificationMetricsRecorder.record(
            selectedSignalSources = setOf(PreorderSignalSource.TITLE, PreorderSignalSource.TAGS),
            classifications = listOf(
                classification(1L, PreorderSignalSource.TITLE, PreorderSignalSource.TAGS),
                classification(2L, PreorderSignalSource.TAGS),
                classification(3L),
            ),
        )

        assertSignalSourceCount(PreorderSignalSource.TITLE, PreorderSignalSourceClassificationMetric.Result.MATCHED, 1)
        assertSignalSourceCount(PreorderSignalSource.TITLE, PreorderSignalSourceClassificationMetric.Result.NOT_MATCHED, 2)
        assertSignalSourceCount(PreorderSignalSource.TAGS, PreorderSignalSourceClassificationMetric.Result.MATCHED, 2)
        assertSignalSourceCount(PreorderSignalSource.TAGS, PreorderSignalSourceClassificationMetric.Result.NOT_MATCHED, 1)
    }

    @Test
    fun `does not count the other signal source, which never matches`() {
        PreorderClassificationMetricsRecorder.record(
            selectedSignalSources = setOf(PreorderSignalSource.OTHER),
            classifications = listOf(classification(1L)),
        )

        assertThatMetric(PreorderSignalSourceClassificationMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `records nothing for a product without variants`() {
        PreorderClassificationMetricsRecorder.record(
            selectedSignalSources = setOf(PreorderSignalSource.TITLE),
            classifications = listOf(),
        )

        assertThatMetric(PreorderVariantClassificationMetric).withAnyLabels().recordedNoMetrics()
        assertThatMetric(PreorderSignalSourceClassificationMetric).withAnyLabels().recordedNoMetrics()
    }

    private fun assertSignalSourceCount(
        signalSource: PreorderSignalSource,
        result: PreorderSignalSourceClassificationMetric.Result,
        count: Int,
    ) {
        assertThatMetric(PreorderSignalSourceClassificationMetric)
            .withLabels(
                PreorderSignalSourceClassificationMetric.Labels.SIGNAL_SOURCE withValue signalSource,
                PreorderSignalSourceClassificationMetric.Labels.RESULT withValue result,
            )
            .hasCountOf(count)
    }

    private fun classification(
        optionId: Long,
        vararg matchedSignalSources: PreorderSignalSource,
    ): VariantPreorderClassification {
        return VariantPreorderClassification(
            posProductOptionId = optionId.toId<DbPosProductOption>(),
            matchedSignalSources = matchedSignalSources.toSet(),
        )
    }
}
