package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.shop_integration.faire.brand.sync.variant_import.metrics.VariantImportPartialImportMetric

internal object VariantImportPartialImportRecorder {
    fun recordIfPartial(
        appliedBatchCount: Int,
        batchCount: Int,
        stopReason: VariantImportPartialImportMetric.StopReason,
    ): Boolean {
        if (appliedBatchCount !in 1..<batchCount) {
            return false
        }

        VariantImportPartialImportMetric.increment(
            VariantImportPartialImportMetric.Labels.STOP_REASON withValue stopReason,
        )
        return true
    }
}
