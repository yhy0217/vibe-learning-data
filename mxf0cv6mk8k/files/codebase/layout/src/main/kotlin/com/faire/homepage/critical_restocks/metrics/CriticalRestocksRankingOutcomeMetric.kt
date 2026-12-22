package com.faire.homepage.critical_restocks.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit

internal object CriticalRestocksRankingOutcomeMetric : LongCounterMetric<CriticalRestocksRankingOutcomeMetric>(
    MetricDefinition(
        name = "faire.layout.critical_restocks.ranking_outcome",
        description = "How an admitted homepage Critical Restocks selection was ranked: with DLV2, or by due_final " +
            "because DLV2 was off, timed out or failed.",
        unit = MetricUnit.REQUEST,
        productArea = ProductArea.LOGGED_IN_HOMEPAGE,
        labels = listOf(Labels.OUTCOME),
    ),
) {
    object Labels : MetricLabels<CriticalRestocksRankingOutcomeMetric>() {
        val OUTCOME = enumLabel<Outcome>(
            name = "outcome",
            description = "The ranking used for the selection; exactly one is recorded per admitted selection.",
        )
    }

    enum class Outcome {
        DLV2,
        DLV2_CACHED,
        DLV2_NO_SCORES,
        DISABLED,
        MISSING_REQUEST_ID,
        TIMEOUT,
        ERROR,
    }
}
