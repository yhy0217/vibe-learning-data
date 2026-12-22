package com.faire.core.event

import com.faire.core.event.metrics.BackfillSplitBackfillEventsMetric
import com.faire.core.event.metrics.BackfillSplitBackfillEventsMetric.Outcome
import com.faire.core.event.metrics.BackfillSplitCallsPerChunkMetric

internal object BackfillSplitShadowMetrics {
    fun record(
        streamName: String,
        wrappers: List<EventWrapper<Event>>,
        dispatchable: (List<EventWrapper<Event>>) -> List<EventWrapper<Event>>,
    ) {
        if (wrappers.none(::isBackfill) || dispatchable(wrappers).none(::isBackfill)) return

        val calls = BackfillChunkPartitioner.grouped(wrappers).map(dispatchable).filter { it.isNotEmpty() }
        BackfillSplitCallsPerChunkMetric.record(
            calls.size,
            BackfillSplitCallsPerChunkMetric.Labels.STREAM_NAME withValue streamName,
            BackfillSplitCallsPerChunkMetric.Labels.STRATEGY withValue BackfillSplitStrategy.GROUPED,
        )
        for (call in calls) {
            val runs = call.map(BackfillChunkPartitioner::backfillRun)
            val backfillEvents = runs.count { it != null }
            if (backfillEvents == 0) continue

            val outcome = if (runs.distinct().size == 1) Outcome.OWN_CALL else Outcome.SHARED_CALL
            BackfillSplitBackfillEventsMetric.record(
                backfillEvents,
                BackfillSplitBackfillEventsMetric.Labels.STREAM_NAME withValue streamName,
                BackfillSplitBackfillEventsMetric.Labels.STRATEGY withValue BackfillSplitStrategy.GROUPED,
                BackfillSplitBackfillEventsMetric.Labels.OUTCOME withValue outcome,
            )
        }
    }

    private fun isBackfill(wrapper: EventWrapper<Event>): Boolean {
        return BackfillChunkPartitioner.backfillRun(wrapper) != null
    }
}
