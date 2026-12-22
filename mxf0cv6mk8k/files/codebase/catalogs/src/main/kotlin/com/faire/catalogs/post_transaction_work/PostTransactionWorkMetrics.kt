@file:TagProductArea(ProductArea.COCKROACH_DB)

package com.faire.catalogs.post_transaction_work

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.LongCounterMetric
import com.faire.core.observability.metrics.LongDistributionMetric
import com.faire.core.observability.metrics.LongGaugeMetric
import com.faire.core.observability.metrics.MetricDefinition
import com.faire.core.observability.metrics.MetricLabel
import com.faire.core.observability.metrics.MetricLabelScope
import com.faire.core.observability.metrics.MetricLabels
import com.faire.core.observability.metrics.labelsOf
import com.faire.core.observability.metrics.toMetricLabels
import com.faire.core.proto.observability.MetricUnit

/**
 * Home for durable post-transaction work metrics. Each nested object is one metric; add new
 * post-transaction-work metrics here rather than creating a file per metric.
 *
 * Every definition defaults to the platform owner, [ProductArea.COCKROACH_DB]. Metrics about a queue's work
 * override that at record time with the queue's owner ([PostTransactionWorkQueueConfig.owningProductArea], as
 * `faire.product_area`, `faire.pod`, `faire.pillar` and `faire.oncall`) and add `ptw_priority`, so monitors route to
 * the owning team. Engine metrics (polls and leases) keep the platform owner.
 */
internal object PostTransactionWorkMetrics {
    private fun ownerLabels(
        queue: PostTransactionWorkQueueConfig<*>,
    ): Array<MetricLabel<PostTransactionWorkPriorityLabelScope, *>> {
        return queue.owningProductArea.toMetricLabels<PostTransactionWorkPriorityLabelScope>() +
            (PostTransactionWorkPriorityLabelScope.Labels.PRIORITY withValue queue.priority)
    }

    /**
     * Counts reclaim outcomes per queue: rows re-leased to a new worker versus rows force-dead-lettered
     * for cycling through reclaim without ever recording an outcome.
     *
     * The [Outcome.FORCE_DEAD_LETTERED] series is the operational signal that a queue has poison-pill or
     * never-completing work; a sustained [Outcome.RECLAIMED] rate flags churn (workers losing leases)
     * even before anything is dead-lettered. The metric is observability only -- the loop is broken in
     * the reclaim transaction regardless of whether anyone is watching.
     */
    object Reclaim :
        LongCounterMetric<Reclaim>(
            MetricDefinition(
                name = "faire.post_transaction_work.reclaim",
                description = "Counts durable post-transaction work rows reclaimed vs. force-dead-lettered, by queue.",
                unit = MetricUnit.ROW,
                productArea = ProductArea.COCKROACH_DB,
                labels = listOf(
                    Labels.QUEUE_NAME,
                    Labels.OUTCOME,
                ),
                sharedLabels = labelsOf(PostTransactionWorkPriorityLabelScope.Labels.PRIORITY),
            ),
        ),
        PostTransactionWorkPriorityLabelScope {
        /** Records [count] rows for [queue] with [outcome]; a non-positive [count] records nothing. */
        fun record(queue: PostTransactionWorkQueueConfig<*>, outcome: Outcome, count: Int) {
            if (count <= 0) {
                return
            }
            record(
                count.toLong(),
                Labels.QUEUE_NAME withValue queue.queueName,
                *ownerLabels(queue),
                Labels.OUTCOME withValue outcome,
            )
        }

        enum class Outcome {
            /** Row re-leased to a new worker after its previous claim expired. */
            RECLAIMED,

            /** Row force-dead-lettered at reclaim time for repeated cycling without a recorded outcome. */
            FORCE_DEAD_LETTERED,
        }

        object Labels : MetricLabels<Reclaim>() {
            val QUEUE_NAME = stringLabel("queue_name")
            val OUTCOME = enumLabel<Outcome>("outcome")
        }
    }

    /**
     * Which worker won a claim: a lease [OWNER] on the parallel hot path, or the backstop [SCAVENGER] sweep. Tags both
     * [ClaimOutcome] -- the per-claim count, so a scavenger's reclaims of orphaned buckets are included -- and
     * [PickupLatency]'s latency split for newly-claimed due rows.
     */
    enum class Claimant {
        /** A pod holding the bucket's lease: the normal parallel hot path. */
        OWNER,

        /** The single-pod backstop sweep that covers buckets no lease owner currently holds. */
        SCAVENGER,
    }

    /**
     * Milliseconds from when a row became due (its `next_attempt_at`) to when a worker claims it, per queue and origin.
     *
     * This is the primary "is the queue keeping up" signal: a rising pickup latency means due work is waiting
     * longer to be picked up, from too few leases, too-slow polling, or a backlog. Recorded only on the initial
     * due-claim path; reclaims of expired leases are counted by [Reclaim] instead, so their much longer wait
     * (a full claim timeout) does not distort this signal.
     */
    object PickupLatency :
        LongDistributionMetric<PickupLatency>(
            MetricDefinition(
                name = "faire.post_transaction_work.pickup_latency",
                description = "Milliseconds from durable work becoming due to a worker claiming it, by queue, origin, and claimant.",
                unit = MetricUnit.MILLISECOND,
                productArea = ProductArea.COCKROACH_DB,
                labels = listOf(
                    Labels.QUEUE_NAME,
                    Labels.ORIGIN,
                    Labels.CLAIMANT,
                ),
                sharedLabels = labelsOf(PostTransactionWorkPriorityLabelScope.Labels.PRIORITY),
            ),
        ),
        PostTransactionWorkPriorityLabelScope {
        /** Records [latencyMillis] for [queue] work with [origin] won by [claimant]; drops negative values. */
        fun record(
            queue: PostTransactionWorkQueueConfig<*>,
            origin: String,
            claimant: Claimant,
            latencyMillis: Long,
        ) {
            record(
                latencyMillis,
                Labels.QUEUE_NAME withValue queue.queueName,
                *ownerLabels(queue),
                Labels.ORIGIN withValue origin,
                Labels.CLAIMANT withValue claimant,
            )
        }

        object Labels : MetricLabels<PickupLatency>() {
            val QUEUE_NAME = stringLabel("queue_name")
            val ORIGIN = stringLabel("origin")
            val CLAIMANT = enumLabel<Claimant>("claimant")
        }
    }

    /**
     * Milliseconds spent in the queue [handler][PostTransactionWorkHandler] for one claim, tagged
     * [Labels.SUCCESS] so the handler failure rate falls out of the same metric (failure count over total
     * count). Times only the handler call itself -- payload decode and the outcome write are excluded.
     */
    object ProcessingLatency :
        LongDistributionMetric<ProcessingLatency>(
            MetricDefinition(
                name = "faire.post_transaction_work.processing_latency",
                description = "Milliseconds spent in the durable post-transaction work handler per claim, by queue, origin and success.",
                unit = MetricUnit.MILLISECOND,
                productArea = ProductArea.COCKROACH_DB,
                labels = listOf(
                    Labels.QUEUE_NAME,
                    Labels.ORIGIN,
                    Labels.SUCCESS,
                ),
                sharedLabels = labelsOf(PostTransactionWorkPriorityLabelScope.Labels.PRIORITY),
            ),
        ),
        PostTransactionWorkPriorityLabelScope {
        /**
         * Records [latencyMillis] for one handler call on [queue] work published with [origin]; [succeeded] is
         * false when the handler threw.
         */
        fun record(
            queue: PostTransactionWorkQueueConfig<*>,
            origin: String,
            succeeded: Boolean,
            latencyMillis: Long,
        ) {
            record(
                latencyMillis,
                Labels.QUEUE_NAME withValue queue.queueName,
                *ownerLabels(queue),
                Labels.ORIGIN withValue origin,
                Labels.SUCCESS withValue succeeded,
            )
        }

        object Labels : MetricLabels<ProcessingLatency>() {
            val QUEUE_NAME = stringLabel("queue_name")
            val ORIGIN = stringLabel("origin")
            val SUCCESS = booleanLabel("success")
        }
    }

    /**
     * Milliseconds from when a row was published to when its handler succeeded, per queue and origin: how stale an
     * adopter's result (e.g. the search index) was. Unlike [PickupLatency], it includes retries and backoff. A row
     * revived from dead-letter keeps its original publish time, so its latency includes the time it spent
     * dead-lettered. For a coalesced subject it measures from the newest record, the one that survived, and carries
     * that record's origin.
     */
    object EndToEndLatency :
        LongDistributionMetric<EndToEndLatency>(
            MetricDefinition(
                name = "faire.post_transaction_work.end_to_end_latency",
                description = "Milliseconds from publishing durable post-transaction work to its handler succeeding, by queue and origin.",
                unit = MetricUnit.MILLISECOND,
                productArea = ProductArea.COCKROACH_DB,
                labels = listOf(
                    Labels.QUEUE_NAME,
                    Labels.ORIGIN,
                ),
                sharedLabels = labelsOf(PostTransactionWorkPriorityLabelScope.Labels.PRIORITY),
            ),
        ),
        PostTransactionWorkPriorityLabelScope {
        /** Records [latencyMillis] for [queue] work with [origin]; the framework drops negative values. */
        fun record(queue: PostTransactionWorkQueueConfig<*>, origin: String, latencyMillis: Long) {
            record(
                latencyMillis,
                Labels.QUEUE_NAME withValue queue.queueName,
                *ownerLabels(queue),
                Labels.ORIGIN withValue origin,
            )
        }

        object Labels : MetricLabels<EndToEndLatency>() {
            val QUEUE_NAME = stringLabel("queue_name")
            val ORIGIN = stringLabel("origin")
        }
    }

    /**
     * Counts what happened to each claimed row, per queue, origin and [claimant][Claimant]: the handler outcome the
     * worker recorded, or why none was. It counts every claim a worker takes -- reclaimed from an expired lease as well
     * as newly due -- so the count split by [Claimant] is the complete "who claimed this work" tally (lease owner vs
     * backstop scavenger). [PickupLatency]'s claimant split, by contrast, covers only newly-claimed due rows.
     *
     * [Result.CLAIM_LOST] means another worker reclaimed the row before this outcome landed -- expected during crash
     * recovery, but a sustained rate means handlers outlive the claim timeout. [Result.WRITE_FAILED] means the outcome
     * write itself failed, so the claim expires and the row is reclaimed and re-run.
     */
    object ClaimOutcome :
        LongCounterMetric<ClaimOutcome>(
            MetricDefinition(
                name = "faire.post_transaction_work.claim_outcome",
                description = "Counts durable post-transaction work claims by recorded outcome, by queue, origin and claimant.",
                unit = MetricUnit.ROW,
                productArea = ProductArea.COCKROACH_DB,
                labels = listOf(
                    Labels.QUEUE_NAME,
                    Labels.ORIGIN,
                    Labels.CLAIMANT,
                    Labels.OUTCOME,
                ),
                sharedLabels = labelsOf(PostTransactionWorkPriorityLabelScope.Labels.PRIORITY),
            ),
        ),
        PostTransactionWorkPriorityLabelScope {
        /** Counts one claim of [queue] work published with [origin], won by [claimant], that ended with [result]. */
        fun record(
            queue: PostTransactionWorkQueueConfig<*>,
            origin: String,
            claimant: Claimant,
            result: Result,
        ) {
            increment(
                Labels.QUEUE_NAME withValue queue.queueName,
                *ownerLabels(queue),
                Labels.ORIGIN withValue origin,
                Labels.CLAIMANT withValue claimant,
                Labels.OUTCOME withValue result,
            )
        }

        enum class Result {
            /** The handler succeeded and the row is done. */
            SUCCEEDED,

            /** The handler failed with retry budget left; the row waits out its backoff. */
            RETRY_SCHEDULED,

            /** The row was dead-lettered: an undecodable payload or a handler out of attempts (see [DeadLetter]). */
            DEAD_LETTERED,

            /** Another worker reclaimed the row first, so this outcome was discarded. */
            CLAIM_LOST,

            /** Writing the outcome failed; the row is re-run after its claim expires. */
            WRITE_FAILED,
        }

        object Labels : MetricLabels<ClaimOutcome>() {
            val QUEUE_NAME = stringLabel("queue_name")
            val ORIGIN = stringLabel("origin")
            val CLAIMANT = enumLabel<Claimant>("claimant")
            val OUTCOME = enumLabel<Result>("outcome")
        }
    }

    /**
     * Counts rows the worker dead-letters, per queue, origin and [Reason].
     *
     * Covers the two worker-driven terminal paths -- a payload that will never decode ([Reason.DECODE_FAILURE])
     * and a handler that exhausted its retry budget ([Reason.MAX_ATTEMPTS]) -- and increments only after the
     * dead-letter outcome is actually written, so a lost claim (reclaimed by another worker) is not counted.
     * The reclaim-driven force-dead-letter path is counted separately by [Reclaim.Outcome.FORCE_DEAD_LETTERED].
     * Any sustained non-zero rate means work is being permanently dropped and needs operator attention.
     */
    object DeadLetter :
        LongCounterMetric<DeadLetter>(
            MetricDefinition(
                name = "faire.post_transaction_work.dead_letter",
                description = "Counts durable post-transaction work rows dead-lettered by the worker, by queue, origin and reason.",
                unit = MetricUnit.ROW,
                productArea = ProductArea.COCKROACH_DB,
                labels = listOf(
                    Labels.QUEUE_NAME,
                    Labels.ORIGIN,
                    Labels.REASON,
                ),
                sharedLabels = labelsOf(PostTransactionWorkPriorityLabelScope.Labels.PRIORITY),
            ),
        ),
        PostTransactionWorkPriorityLabelScope {
        /** Increments the dead-letter count for [queue] work published with [origin], with [reason]. */
        fun record(queue: PostTransactionWorkQueueConfig<*>, origin: String, reason: Reason) {
            increment(
                Labels.QUEUE_NAME withValue queue.queueName,
                *ownerLabels(queue),
                Labels.ORIGIN withValue origin,
                Labels.REASON withValue reason,
            )
        }

        enum class Reason {
            /** Payload could not be decoded; a retry can never succeed, so the row is dead-lettered immediately. */
            DECODE_FAILURE,

            /** Handler kept failing until the row reached its `maxAttempts` budget. */
            MAX_ATTEMPTS,
        }

        object Labels : MetricLabels<DeadLetter>() {
            val QUEUE_NAME = stringLabel("queue_name")
            val ORIGIN = stringLabel("origin")
            val REASON = enumLabel<Reason>("reason")
        }
    }

    /**
     * Counts work published per queue and origin, recorded after the publishing transaction commits, so rolled-back and
     * retried transactions are not counted. This is the denominator for success and failure rates: compare it with
     * [ClaimOutcome] (and the dead-lettered [Backlog]) to see what share of published work succeeded or was lost to
     * dead-letter, the way SQS sent counts are compared with job handler results.
     */
    object Published :
        LongCounterMetric<Published>(
            MetricDefinition(
                name = "faire.post_transaction_work.published",
                description = "Counts durable post-transaction work committed by publishers, by queue and origin.",
                unit = MetricUnit.ROW,
                productArea = ProductArea.COCKROACH_DB,
                labels = listOf(
                    Labels.QUEUE_NAME,
                    Labels.ORIGIN,
                ),
                sharedLabels = labelsOf(PostTransactionWorkPriorityLabelScope.Labels.PRIORITY),
            ),
        ),
        PostTransactionWorkPriorityLabelScope {
        /** Counts one committed publish to [queue] with [origin]. */
        fun record(queue: PostTransactionWorkQueueConfig<*>, origin: String) {
            increment(
                Labels.QUEUE_NAME withValue queue.queueName,
                *ownerLabels(queue),
                Labels.ORIGIN withValue origin,
            )
        }

        object Labels : MetricLabels<Published>() {
            val QUEUE_NAME = stringLabel("queue_name")
            val ORIGIN = stringLabel("origin")
        }
    }

    /**
     * Counts bucket polls per queue by [Result]: the worker heartbeat. A pod polls each bucket it owns once per poll
     * interval, so a queue with no polls has no running worker, and [Result.FAILED] polls mean the lease transaction
     * (reclaim, coalesce, claim) is failing -- usually the database.
     */
    object Poll : LongCounterMetric<Poll>(
        MetricDefinition(
            name = "faire.post_transaction_work.poll",
            description = "Counts durable post-transaction work bucket polls, by queue and result.",
            unit = MetricUnit.OPERATION,
            productArea = ProductArea.COCKROACH_DB,
            labels = listOf(
                Labels.QUEUE_NAME,
                Labels.RESULT,
            ),
        ),
    ) {
        /** Counts one poll of a [queueName] bucket with [result]. */
        fun record(queueName: String, result: Result) {
            increment(
                Labels.QUEUE_NAME withValue queueName,
                Labels.RESULT withValue result,
            )
        }

        enum class Result {
            /** The lease transaction committed; any leased work was dispatched to the handler. */
            SUCCEEDED,

            /** The lease transaction failed and rolled back; the bucket is retried next cycle. */
            FAILED,
        }

        object Labels : MetricLabels<Poll>() {
            val QUEUE_NAME = stringLabel("queue_name")
            val RESULT = enumLabel<Result>("result")
        }
    }

    /**
     * The companion breakdown to [Poll]'s [Poll.Result.FAILED] count: when the lease transaction rolls back, why.
     * [Poll] stays the heartbeat (did a cycle run, pass or fail); this splits the failures by [Reason] so a rising
     * rate can be read and alerted on without digging through logs. [Reason.CONTENTION] is the one we most want to see
     * on its own -- it points at claim-query contention, which lease and bucket tuning can relieve -- versus a
     * connection/timeout problem that needs more capacity. Reasons come from [PollFailureClassifier]; the exact
     * exception still rides the "Failed to lease work" warn log for drill-down.
     */
    object PollFailure : LongCounterMetric<PollFailure>(
        MetricDefinition(
            name = "faire.post_transaction_work.poll_failure",
            description = "Counts failed durable post-transaction work bucket polls, by queue and reason.",
            unit = MetricUnit.OPERATION,
            productArea = ProductArea.COCKROACH_DB,
            labels = listOf(
                Labels.QUEUE_NAME,
                Labels.REASON,
            ),
        ),
    ) {
        /** Counts one failed poll of a [queueName] bucket attributed to [reason]. */
        fun record(queueName: String, reason: Reason) {
            increment(
                Labels.QUEUE_NAME withValue queueName,
                Labels.REASON withValue reason,
            )
        }

        enum class Reason {
            /** Lock or serialization contention: deadlock, CRDB 40001, or a stale/optimistic lock. */
            CONTENTION,

            /** A connection or timeout problem: pool exhaustion, acquire timeout, dropped/slow connection. */
            INFRASTRUCTURE,

            /** A shutdown interrupt reached the poll mid-transaction; expected on deploy, not a database fault. */
            INTERRUPTED,

            /** A code defect in the lease path (NPE, bad cast, illegal state) rather than an environmental failure. */
            BUG,

            /** Unclassified; read the correlated "Failed to lease work" log for the exception. */
            OTHER,
        }

        object Labels : MetricLabels<PollFailure>() {
            val QUEUE_NAME = stringLabel("queue_name")
            val REASON = enumLabel<Reason>("reason")
        }
    }

    /**
     * Milliseconds one pod spends on a queue's poll cycle -- leasing and processing every bucket it owns -- before it
     * sleeps for the poll interval. Recorded only when the pod owns at least one lease. Cycles far longer than the poll
     * interval mean the pod is busy processing rather than waiting for work; raise the queue's claim leases to spread
     * its buckets across more pods.
     */
    object PollCycleDuration : LongDistributionMetric<PollCycleDuration>(
        MetricDefinition(
            name = "faire.post_transaction_work.poll_cycle_duration",
            description = "Milliseconds a pod spends on one durable post-transaction work poll cycle, by queue.",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.COCKROACH_DB,
            labels = listOf(Labels.QUEUE_NAME),
        ),
    ) {
        /** Records [durationMillis] for one [queueName] poll cycle. */
        fun record(queueName: String, durationMillis: Long) {
            record(durationMillis, Labels.QUEUE_NAME withValue queueName)
        }

        object Labels : MetricLabels<PollCycleDuration>() {
            val QUEUE_NAME = stringLabel("queue_name")
        }
    }

    object ScavengerSweepDuration : LongDistributionMetric<ScavengerSweepDuration>(
        MetricDefinition(
            name = "faire.post_transaction_work.scavenger_sweep_duration",
            description = "Time spent attempting one scavenger sweep of a queue, including polling and handlers.",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.COCKROACH_DB,
            labels = listOf(Labels.QUEUE_NAME),
        ),
    ) {
        fun track(queueName: String, sweep: () -> Unit) {
            trackExecutionTime(listOf(Labels.QUEUE_NAME withValue queueName), sweep)
        }

        object Labels : MetricLabels<ScavengerSweepDuration>() {
            val QUEUE_NAME = stringLabel("queue_name")
        }
    }

    object OwnerLeaseFirstPollDelay : LongDistributionMetric<OwnerLeaseFirstPollDelay>(
        MetricDefinition(
            name = "faire.post_transaction_work.owner_lease_first_poll_delay",
            description = "Time from observing lease acquisition to the first successful bucket poll on that lease.",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.COCKROACH_DB,
            labels = listOf(Labels.QUEUE_NAME),
        ),
    ) {
        fun record(queueName: String, durationMillis: Long) {
            record(durationMillis, Labels.QUEUE_NAME withValue queueName)
        }

        object Labels : MetricLabels<OwnerLeaseFirstPollDelay>() {
            val QUEUE_NAME = stringLabel("queue_name")
        }
    }

    object OwnerShutdownDuration : LongDistributionMetric<OwnerShutdownDuration>(
        MetricDefinition(
            name = "faire.post_transaction_work.owner_shutdown_duration",
            description = "Time spent joining a queue's owner poller, closing its worker, and releasing its lease pool.",
            unit = MetricUnit.MILLISECOND,
            productArea = ProductArea.COCKROACH_DB,
            labels = listOf(Labels.QUEUE_NAME, Labels.POLLER_STOPPED),
        ),
    ) {
        fun record(queueName: String, durationMillis: Long, pollerStopped: Boolean) {
            record(durationMillis, Labels.QUEUE_NAME withValue queueName, Labels.POLLER_STOPPED withValue pollerStopped)
        }

        object Labels : MetricLabels<OwnerShutdownDuration>() {
            val QUEUE_NAME = stringLabel("queue_name")
            val POLLER_STOPPED = booleanLabel("poller_stopped")
        }
    }

    /**
     * The claim-lease count a pod applies to a queue: how many leases the queue's buckets are split across. Every running
     * pod reports it each poll cycle; read it with `max`.
     */
    object ClaimLeases : LongGaugeMetric<ClaimLeases>(
        MetricDefinition(
            name = "faire.post_transaction_work.claim_leases",
            description = "Claim leases a durable post-transaction work queue's buckets are split across, by queue.",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.COCKROACH_DB,
            labels = listOf(Labels.QUEUE_NAME),
        ),
    ) {
        /** Records the [claimLeases] applied to [queueName]. */
        fun record(queueName: String, claimLeases: Int) {
            record(claimLeases, Labels.QUEUE_NAME withValue queueName)
        }

        object Labels : MetricLabels<ClaimLeases>() {
            val QUEUE_NAME = stringLabel("queue_name")
        }
    }

    /**
     * How many of a queue's claim leases one pod owns, reported by every running pod each poll cycle (0 when it owns
     * none). Summed across pods it should equal [ClaimLeases]; a smaller sum means some buckets have no worker, and
     * their work stalls until a pod picks the lease up.
     */
    object OwnedLeases : LongGaugeMetric<OwnedLeases>(
        MetricDefinition(
            name = "faire.post_transaction_work.owned_leases",
            description = "Claim leases one pod owns for a durable post-transaction work queue, by queue.",
            unit = MetricUnit.UNIT,
            productArea = ProductArea.COCKROACH_DB,
            labels = listOf(Labels.QUEUE_NAME),
        ),
    ) {
        /** Records the [ownedLeases] this pod holds for [queueName]. */
        fun record(queueName: String, ownedLeases: Int) {
            record(ownedLeases, Labels.QUEUE_NAME withValue queueName)
        }

        object Labels : MetricLabels<OwnedLeases>() {
            val QUEUE_NAME = stringLabel("queue_name")
        }
    }

    /**
     * A queue's unfinished rows in each [State], sampled periodically by [PostTransactionWorkBacklogSampler] on one pod.
     *
     * Shows where work is piling up even when nothing is being claimed: [State.DUE] growing means workers are not
     * keeping up; [State.CLAIM_EXPIRED] staying above zero means abandoned claims are not being reclaimed;
     * [State.DEAD_LETTERED] is the standing count the re-enqueue backfill drains.
     */
    object Backlog :
        LongGaugeMetric<Backlog>(
            MetricDefinition(
                name = "faire.post_transaction_work.backlog",
                description = "Unfinished durable post-transaction work rows, by queue and lifecycle state, sampled periodically.",
                unit = MetricUnit.ROW,
                productArea = ProductArea.COCKROACH_DB,
                labels = listOf(
                    Labels.QUEUE_NAME,
                    Labels.STATE,
                ),
                sharedLabels = labelsOf(PostTransactionWorkPriorityLabelScope.Labels.PRIORITY),
            ),
        ),
        PostTransactionWorkPriorityLabelScope {
        /** Records every state of [backlog] for [queue]. */
        fun record(queue: PostTransactionWorkQueueConfig<*>, backlog: PostTransactionWorkBacklog) {
            recordState(queue, State.DUE, backlog.due)
            recordState(queue, State.RETRY_BACKOFF, backlog.retryBackoff)
            recordState(queue, State.IN_FLIGHT, backlog.inFlight)
            recordState(queue, State.CLAIM_EXPIRED, backlog.claimExpired)
            recordState(queue, State.DEAD_LETTERED, backlog.deadLettered)
        }

        private fun recordState(queue: PostTransactionWorkQueueConfig<*>, state: State, count: Long) {
            record(
                count,
                Labels.QUEUE_NAME withValue queue.queueName,
                *ownerLabels(queue),
                Labels.STATE withValue state,
            )
        }

        /** Lifecycle stages of unfinished work; see [PostTransactionWorkBacklog] for what each one counts. */
        enum class State {
            DUE,
            RETRY_BACKOFF,
            IN_FLIGHT,
            CLAIM_EXPIRED,
            DEAD_LETTERED,
        }

        object Labels : MetricLabels<Backlog>() {
            val QUEUE_NAME = stringLabel("queue_name")
            val STATE = enumLabel<State>("state")
        }
    }

    /**
     * Milliseconds a queue's longest-waiting due row has been due, sampled with [Backlog]; 0 when nothing is due.
     *
     * The primary "is this queue stuck" signal. [PickupLatency] is recorded only when a worker claims a row, so it goes
     * quiet when nothing claims; this keeps rising instead -- whether the cause is a stalled worker, a bucket no worker
     * owns, or handlers too slow for the inflow.
     */
    object OldestDueAge :
        LongGaugeMetric<OldestDueAge>(
            MetricDefinition(
                name = "faire.post_transaction_work.oldest_due_age",
                description = "Milliseconds the longest-waiting due durable post-transaction work row has been due, by queue.",
                unit = MetricUnit.MILLISECOND,
                productArea = ProductArea.COCKROACH_DB,
                labels = listOf(
                    Labels.QUEUE_NAME,
                ),
                sharedLabels = labelsOf(PostTransactionWorkPriorityLabelScope.Labels.PRIORITY),
            ),
        ),
        PostTransactionWorkPriorityLabelScope {
        /** Records [ageMillis] for [queue]. */
        fun record(queue: PostTransactionWorkQueueConfig<*>, ageMillis: Long) {
            record(ageMillis, Labels.QUEUE_NAME withValue queue.queueName, *ownerLabels(queue))
        }

        object Labels : MetricLabels<OldestDueAge>() {
            val QUEUE_NAME = stringLabel("queue_name")
        }
    }

    /**
     * Counts rows deleted by claim-time coalescing, per queue: older duplicates removed because a newer same-subject
     * row exists (only queues with [PostTransactionWorkQueueConfig.subjectIsUnitOfWork] enabled emit this).
     *
     * This is the readout of avoided redundant processing -- a high rate means a subject is churning out duplicate
     * work faster than it is drained, which is exactly the reindex load coalescing removes. Observability only; the
     * survivor is picked in the claim transaction regardless of whether anyone is watching.
     */
    object Coalesced :
        LongCounterMetric<Coalesced>(
            MetricDefinition(
                name = "faire.post_transaction_work.coalesced",
                description = "Counts durable post-transaction work rows deleted by newer same-subject work, by queue.",
                unit = MetricUnit.ROW,
                productArea = ProductArea.COCKROACH_DB,
                labels = listOf(Labels.QUEUE_NAME),
                sharedLabels = labelsOf(PostTransactionWorkPriorityLabelScope.Labels.PRIORITY),
            ),
        ),
        PostTransactionWorkPriorityLabelScope {
        /** Records [count] deleted rows for [queue]; a non-positive [count] records nothing. */
        fun record(queue: PostTransactionWorkQueueConfig<*>, count: Long) {
            if (count <= 0) {
                return
            }
            record(
                count,
                Labels.QUEUE_NAME withValue queue.queueName,
                *ownerLabels(queue),
            )
        }

        object Labels : MetricLabels<Coalesced>() {
            val QUEUE_NAME = stringLabel("queue_name")
        }
    }
}

/** Labels shared by every queue-scoped post-transaction work metric, so they can be split by the queue's priority. */
internal interface PostTransactionWorkPriorityLabelScope : MetricLabelScope {
    object Labels : MetricLabels<PostTransactionWorkPriorityLabelScope>() {
        val PRIORITY = enumLabel<PostTransactionWorkPriority>("ptw_priority")
    }
}
