@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.post_transaction_work

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

/**
 * Physical partitioning of a queue's rows across claim buckets.
 *
 * This is set-once schema for a queue, not a tuning knob. A row's `claim_bucket` is assigned at
 * publish time from [claimBuckets] and workers own buckets by `bucket % claimLeases`, so the value
 * shapes how existing rows are laid out in the `post_transaction_work` table. Size it generously up
 * front and scale throughput at runtime through the lease count ([PostTransactionWorkDynamicConfig]),
 * which stays within `1..claimBuckets` -- do not resize [claimBuckets] to scale.
 *
 * [claimBuckets] MUST NOT change once a queue carries rows, and especially not for a subject-keyed
 * queue ([PostTransactionWorkQueueConfig.subjectIsUnitOfWork]): a subject's bucket is
 * `hash(subject) % claimBuckets`, so changing it remaps subjects, splits a subject's existing and new
 * rows across different buckets, and voids the coalescing and per-subject serialization guards (both
 * bucket-scoped) until the old buckets drain. It is only ever set as a compile-time constant, so any
 * change is release-gated rather than a silent runtime flip.
 *
 * If you ever do need to change it on a live subject-keyed queue, there are two ways out: drain the
 * queue first so no subject straddles the old and new buckets, or make the guards cross-bucket -- drop
 * `claim_bucket` from the serialization `NOT EXISTS` so a subject's live claim gates across every bucket
 * (CRDB SERIALIZABLE settles the straddle race), at the cost of bringing back a
 * `(queue_name, subject) WHERE state='claimed'` index. We went with a generously-sized fixed count
 * instead, so neither is wired up today.
 *
 * @param claimBuckets number of buckets in the hot claim path. Most queues should use the default
 *   (256) unless a concrete workload proves otherwise.
 */
data class PostTransactionWorkShardSpace(
    val claimBuckets: Int = DEFAULT_CLAIM_BUCKETS,
) {
    init {
        require(claimBuckets > 0) { "claimBuckets must be positive, got $claimBuckets" }
    }

    /** Assigns a bucket deterministically from [subject] for entity-scoped work. */
    fun bucketForSubject(subject: String): Long =
        ((subject.hashCode() and Int.MAX_VALUE) % claimBuckets).toLong()

    /** Assigns a random bucket for standalone work with no natural subject. */
    fun randomBucket(): Long =
        (Math.random() * claimBuckets).toLong()

    /** Returns every bucket owned by [leaseIndex] under the modulo mapping `bucket % claimLeases == leaseIndex`. */
    fun bucketsForLease(leaseIndex: Int, claimLeases: Int): List<Long> {
        require(leaseIndex in 0 until claimLeases) {
            "leaseIndex ($leaseIndex) must be in 0 until claimLeases ($claimLeases)"
        }
        return (leaseIndex until claimBuckets step claimLeases).map { it.toLong() }
    }

    companion object {
        const val DEFAULT_CLAIM_BUCKETS = 256
    }
}
