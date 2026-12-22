package com.faire.carts.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import java.time.Duration

internal object CartUpdateWriteTransactionReadsMetric : LongDistributionMetric<CartUpdateWriteTransactionReadsMetric>(
    MetricDefinition(
        name = "faire.carts.cart_update.write_transaction_reads",
        description = "Time a retailer cart update write transaction attempt spends loading and checking its " +
            "inputs, before it modifies any cart item. A retried transaction is timed once per attempt.",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.CART,
        labels = listOf(
            Labels.PATH,
        ),
    ),
) {
    enum class Path {
        PRODUCER_GRAPH,
        CURRENT,
    }

    object Labels : MetricLabels<CartUpdateWriteTransactionReadsMetric>() {
        val PATH = enumLabel<Path>(
            name = "path",
            description = "PRODUCER_GRAPH when the update runs through CartUpdateWriteGraph with preloaded inputs.",
        )
    }

    fun record(path: Path, duration: Duration) {
        record(duration.toMillis(), Labels.PATH withValue path)
    }
}
