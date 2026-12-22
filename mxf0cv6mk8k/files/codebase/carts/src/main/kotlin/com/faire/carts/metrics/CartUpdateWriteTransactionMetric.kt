package com.faire.carts.metrics

import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.proto.observability.MetricUnit
import java.time.Duration

internal object CartUpdateWriteTransactionMetric : LongDistributionMetric<CartUpdateWriteTransactionMetric>(
    MetricDefinition(
        name = "faire.carts.cart_update.write_transaction",
        description = "Time from the start of a retailer cart update write transaction attempt to its commit, " +
            "excluding the post-commit tasks the update adds. Only committed attempts are recorded.",
        unit = MetricUnit.MILLISECOND,
        productArea = ProductArea.CART,
        labels = listOf(
            Labels.PATH,
        ),
    ),
) {
    object Labels : MetricLabels<CartUpdateWriteTransactionMetric>() {
        val PATH = enumLabel<CartUpdateWriteTransactionReadsMetric.Path>(
            name = "path",
            description = "PRODUCER_GRAPH when the update runs through CartUpdateWriteGraph with preloaded inputs.",
        )
    }

    fun record(path: CartUpdateWriteTransactionReadsMetric.Path, duration: Duration) {
        record(duration.toMillis(), Labels.PATH withValue path)
    }
}
