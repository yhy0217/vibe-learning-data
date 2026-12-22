package com.faire.catalogs.pricing_parity.downrank.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.LongGaugeMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal enum class PricingDownrankSyncMetricMode {
    OFF,
    SHADOW,
    WRITE,
}

internal enum class PricingDownrankSyncMetricOutcome {
    SUCCESS,
    SKIPPED_OFF,
    GUARD_TRIPPED,
    PARTIAL_FAILURE,
    FAILED,
}

internal object PricingDownrankSyncRunMetric : LongCounterMetric<PricingDownrankSyncRunMetric>(
    MetricDefinition(
        name = "faire.catalogs.pricing_parity.downrank.sync.run",
        description = "Count of SyncPricingDownrankProductsTask runs by mode and outcome.",
        unit = MetricUnit.UNIT,
        productArea = ProductArea.PRICING_PARITY,
        labels = listOf(Labels.MODE, Labels.OUTCOME),
    ),
) {
    object Labels : MetricLabels<PricingDownrankSyncRunMetric>() {
        val MODE = enumLabel<PricingDownrankSyncMetricMode>("mode")
        val OUTCOME = enumLabel<PricingDownrankSyncMetricOutcome>("outcome")
    }
}

internal object PricingDownrankSyncDurationMetric : LongDistributionMetric<PricingDownrankSyncDurationMetric>(
    MetricDefinition(
        name = "faire.catalogs.pricing_parity.downrank.sync.duration",
        description = "Duration of SyncPricingDownrankProductsTask runs in milliseconds by mode and outcome.",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.PRICING_PARITY,
        labels = listOf(Labels.MODE, Labels.OUTCOME),
    ),
) {
    object Labels : MetricLabels<PricingDownrankSyncDurationMetric>() {
        val MODE = enumLabel<PricingDownrankSyncMetricMode>("mode")
        val OUTCOME = enumLabel<PricingDownrankSyncMetricOutcome>("outcome")
    }
}

internal object PricingDownrankSignalActiveProductsMetric :
    LongGaugeMetric<PricingDownrankSignalActiveProductsMetric>(
        MetricDefinition(
            name = "faire.catalogs.pricing_parity.downrank.signal.active_products",
            description = "Number of active downranked products evaluated per signal and combined set.",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.PRICING_PARITY,
            labels = listOf(Labels.MODE, Labels.SIGNAL),
        ),
    ) {
    const val COMBINED_SIGNAL_LABEL = "COMBINED"

    object Labels : MetricLabels<PricingDownrankSignalActiveProductsMetric>() {
        val MODE = enumLabel<PricingDownrankSyncMetricMode>("mode")
        val SIGNAL = stringLabel("signal")
    }
}

internal object PricingDownrankRowsWrittenMetric : LongGaugeMetric<PricingDownrankRowsWrittenMetric>(
    MetricDefinition(
        name = "faire.catalogs.pricing_parity.downrank.sync.rows_written",
        description = "Number of active, lifted, and failed product rows written to shared.pricing_downrank_products.",
        unit = MetricUnit.ROW,
        productArea = ProductArea.PRICING_PARITY,
        labels = listOf(Labels.WRITE_TYPE),
    ),
) {
    enum class WriteType {
        ACTIVE,
        LIFTED,
        FAILED,
    }

    object Labels : MetricLabels<PricingDownrankRowsWrittenMetric>() {
        val WRITE_TYPE = enumLabel<WriteType>("write_type")
    }
}

internal object PricingDownrankBadRunGuardTrippedMetric :
    LongCounterMetric<PricingDownrankBadRunGuardTrippedMetric>(
        MetricDefinition(
            name = "faire.catalogs.pricing_parity.downrank.bad_run_guard.tripped",
            description = "Count of pricing downrank sync runs blocked or flagged by bad-run guardrails.",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.PRICING_PARITY,
            labels = listOf(Labels.MODE, Labels.REASON),
        ),
    ) {
    enum class Reason {
        EXCEEDED_MAX_CHANGED_PRODUCTS,
        EXCEEDED_MAX_CHANGE_PERCENT,
        EXCEEDED_BOTH,
        EXCEEDED_MAX_INITIAL_ACTIVE_PRODUCTS,
    }

    object Labels : MetricLabels<PricingDownrankBadRunGuardTrippedMetric>() {
        val MODE = enumLabel<PricingDownrankSyncMetricMode>("mode")
        val REASON = enumLabel<Reason>("reason")
    }
}
