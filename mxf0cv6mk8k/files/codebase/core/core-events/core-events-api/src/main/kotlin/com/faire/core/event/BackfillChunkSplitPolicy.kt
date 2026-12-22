package com.faire.core.event

/**
 * Controls whether [BatchEventConsumer] chunks containing backfill events are partitioned by backfill run.
 */
enum class BackfillChunkSplitPolicy {
    SPLIT,
    DO_NOT_SPLIT,
}
