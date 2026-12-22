package com.faire.catalogs.post_transaction_work

/**
 * Runtime-tunable configuration for a durable post-transaction work queue.
 *
 * Unlike [PostTransactionWorkQueueConfig], whose fields are fixed for the lifetime of a queue, these
 * values are re-read once per poll cycle so the worker runtime can adapt without a restart. Supply
 * them through [PostTransactionWorkQueueConfig.dynamicConfigProvider], typically backed by a setting.
 *
 * Validation is intentionally not enforced here: an out-of-range value from a live setting is handled
 * gracefully by the runtime (rejected and ignored during reconcile, clamped with a warning at startup)
 * rather than by throwing from the provider on every poll. See [PostTransactionWorkLeaseScaling].
 *
 * @param claimLeases number of ownership slots in the queue's lease pool. Each owned lease maps
 *   deterministically to a subset of the queue's [PostTransactionWorkShardSpace.claimBuckets] via
 *   `bucket % claimLeases == leaseIndex`. This is the normal concurrency knob -- raise it to add
 *   parallelism without resizing the bucket space. It must stay within `1..claimBuckets`. Full-bucket
 *   coverage does not depend on it: when the worker fleet scales below this count some leases go unheld,
 *   and the backstop scavenger (`PostTransactionWorkScavenger`) sweeps the buckets they would have swept,
 *   so this stays a pure throughput knob rather than also a coverage floor.
 * @param maxHandlerConcurrency how many of this queue's claimed handlers a single pod runs at once. The worker clamps
 *   it to `1..claimBatchSize` -- a batch never holds more rows than that -- and resizes its handler pool to it each
 *   poll cycle, so it is tunable at runtime. 1 runs the batch serially. Only a queue that treats the subject as its
 *   unit of work ([PostTransactionWorkQueueConfig.subjectIsUnitOfWork]) dispatches in parallel; without that a batch
 *   always runs serially regardless of this value. Bound it per queue to cap how much of a pod's shared resources
 *   (DB connections, threads) one work type consumes, rather than sharing a pod-wide pool. Defaults to 1.
 */
data class PostTransactionWorkDynamicConfig(
    val claimLeases: Int,
    val maxHandlerConcurrency: Int = 1,
)
