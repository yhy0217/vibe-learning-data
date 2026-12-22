package com.faire.shop_integration.link.brand.preorder_sync

internal object PreorderClassificationMetricsRecorder {
    fun record(
        selectedSignalSources: Set<PreorderSignalSource>,
        classifications: List<VariantPreorderClassification>,
    ) {
        val preorderCount = classifications.count { it.isPreorder }.toLong()
        recordVariants(PreorderVariantClassificationMetric.Result.PREORDER, preorderCount)
        recordVariants(PreorderVariantClassificationMetric.Result.NOT_PREORDER, classifications.size - preorderCount)
        for (signalSource in selectedSignalSources - PreorderSignalSource.OTHER) {
            val matchedCount = classifications.count { signalSource in it.matchedSignalSources }.toLong()
            recordSignalSource(signalSource, PreorderSignalSourceClassificationMetric.Result.MATCHED, matchedCount)
            recordSignalSource(
                signalSource,
                PreorderSignalSourceClassificationMetric.Result.NOT_MATCHED,
                classifications.size - matchedCount,
            )
        }
    }

    private fun recordVariants(result: PreorderVariantClassificationMetric.Result, count: Long) {
        if (count > 0) {
            PreorderVariantClassificationMetric.record(
                count,
                PreorderVariantClassificationMetric.Labels.RESULT withValue result,
            )
        }
    }

    private fun recordSignalSource(
        signalSource: PreorderSignalSource,
        result: PreorderSignalSourceClassificationMetric.Result,
        count: Long,
    ) {
        if (count > 0) {
            PreorderSignalSourceClassificationMetric.record(
                count,
                PreorderSignalSourceClassificationMetric.Labels.SIGNAL_SOURCE withValue signalSource,
                PreorderSignalSourceClassificationMetric.Labels.RESULT withValue result,
            )
        }
    }
}
