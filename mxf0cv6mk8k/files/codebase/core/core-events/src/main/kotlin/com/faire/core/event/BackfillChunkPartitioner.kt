package com.faire.core.event

import com.faire.core.logging.RootWorkloadAttribution

internal enum class BackfillSplitStrategy {
    GROUPED,
}

internal object BackfillChunkPartitioner {
    fun grouped(wrappers: List<EventWrapper<Event>>): List<List<EventWrapper<Event>>> {
        val runByKey = wrappers.groupBy { it.event.shardingKey() }
            .mapValues { (_, keyWrappers) -> keyWrappers.map(::backfillRun).distinct().singleOrNull() }
        return wrappers.groupBy { runByKey.getValue(it.event.shardingKey()) }.values.toList()
    }

    fun backfillRun(wrapper: EventWrapper<Event>): String? {
        return wrapper.root_operation_id?.takeIf {
            RootWorkloadAttribution.resolve(wrapper.root_operation_type, it) != null
        }
    }
}
