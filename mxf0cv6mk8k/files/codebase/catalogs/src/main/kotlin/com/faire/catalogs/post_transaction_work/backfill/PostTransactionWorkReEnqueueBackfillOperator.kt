@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.catalogs.post_transaction_work.backfill

import app.cash.backfila.client.spi.BackfilaParametersOperator
import app.cash.backfila.client.spi.BackfillOperator
import app.cash.backfila.protos.clientservice.GetNextBatchRangeRequest
import app.cash.backfila.protos.clientservice.GetNextBatchRangeResponse
import app.cash.backfila.protos.clientservice.GetNextBatchRangeResponse.Batch
import app.cash.backfila.protos.clientservice.KeyRange
import app.cash.backfila.protos.clientservice.PrepareBackfillRequest
import app.cash.backfila.protos.clientservice.PrepareBackfillResponse
import app.cash.backfila.protos.clientservice.RunBatchRequest
import app.cash.backfila.protos.clientservice.RunBatchResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import app.cash.backfila.client.Backfill as SpiBackfill

/**
 * Custom Backfila operator that re-enqueues dead-lettered durable-work rows so the normal worker re-drives them.
 *
 * `post_transaction_work` is not a Hibernate entity, so this drives the Cash Backfila SPI directly rather than through
 * the Hibernate backend. The model is a keyed datasource:
 *
 *  - Each partition is one registered queue that has dead-letters; its backfill range is the queue's inclusive
 *    (createdAt, workId) dead-letter bounds. Partitions come from [registeredQueueNames] rather than from scanning the
 *    table, so every read is scoped to one queue and served by the queue-prefixed dead-letter index. Dead-letters in a
 *    queue the service no longer registers are never revived: no worker would pick them up, and removing them is the
 *    reaping policy's job.
 *  - A batch is a keyset page of that range; running it resets those rows to pending via the store's key-range
 *    re-enqueue.
 *
 * A partition's range is fixed at prepare time: the first page starts at its low end (inclusive) and each later page
 * continues strictly after the previous batch's end. A reset row leaves the dead-letter set but keeps its
 * (createdAt, workId), so the forward cursor never revisits it and batches never overlap. Rows that dead-letter after
 * prepare with a key outside the fixed range -- below its low end or past its high end -- are left for a later re-run
 * (re-enqueue is idempotent), which is the accepted completeness trade-off for real Backfila counts, progress, and
 * resume.
 *
 * Custom Backfila key ranges are rejected: the cursor is an opaque binary key nobody can type, so runs are narrowed
 * with [ReEnqueueDeadLettersParameters.queueName] instead.
 */
internal class PostTransactionWorkReEnqueueBackfillOperator(
    private val reEnqueuer: PostTransactionWorkReEnqueuer,
    private val parametersOperator: BackfilaParametersOperator<ReEnqueueDeadLettersParameters>,
    private val registeredQueueNames: Set<String>,
) : BackfillOperator {
    override val backfill: SpiBackfill = PostTransactionWorkReEnqueueDeadLettersBackfill

    override fun name(): String = BACKFILL_NAME

    override fun prepareBackfill(request: PrepareBackfillRequest): PrepareBackfillResponse {
        require(request.range?.start == null && request.range?.end == null) {
            "Custom key ranges are not supported; narrow the run with the queueName parameter"
        }
        val parameters = parametersOperator.constructBackfillConfig(request).parameters
        val queueFilter = parameters.queueName.ifBlank { null }
        require(queueFilter == null || queueFilter in registeredQueueNames) {
            "Queue '$queueFilter' is not registered; registered queues: ${registeredQueueNames.sorted()}"
        }
        val partitions = (queueFilter?.let(::listOf) ?: registeredQueueNames.sorted())
            .mapNotNull { queue ->
                val bounds = reEnqueuer.bounds(queue) ?: return@mapNotNull null
                PrepareBackfillResponse.Partition.Builder()
                    .partition_name(queue)
                    .backfill_range(
                        KeyRange.Builder()
                            .start(PostTransactionWorkDeadLetterCursor.encode(bounds.min))
                            .end(PostTransactionWorkDeadLetterCursor.encode(bounds.max))
                            .build(),
                    )
                    .estimated_record_count(reEnqueuer.count(queue))
                    .build()
            }
        return PrepareBackfillResponse.Builder()
            .partitions(partitions)
            .parameters(request.parameters)
            .build()
    }

    override fun getNextBatchRange(request: GetNextBatchRangeRequest): GetNextBatchRangeResponse {
        require(request.batch_size > 0) { "batch size must be > 0" }
        require(request.compute_count_limit > 0) { "compute count limit must be > 0" }
        val rangeStart = request.backfill_range.start
        val rangeEnd = request.backfill_range.end
        if (rangeStart == null || rangeEnd == null) {
            // This partition had no dead-letters when it was prepared, so there is nothing to page.
            return GetNextBatchRangeResponse.Builder().batches(listOf()).build()
        }
        val queueName = request.partition_name
        val from = PostTransactionWorkDeadLetterCursor.decode(rangeStart)
        val upTo = PostTransactionWorkDeadLetterCursor.decode(rangeEnd)

        val batches = ArrayList<Batch>()
        var cursor = request.previous_end_key?.let { PostTransactionWorkDeadLetterCursor.decode(it) }
        while (batches.size < request.compute_count_limit) {
            val page = if (cursor == null) {
                reEnqueuer.scanKeysFrom(queueName = queueName, from = from, upTo = upTo, limit = request.batch_size)
            } else {
                reEnqueuer.scanKeysAfter(queueName = queueName, after = cursor, upTo = upTo, limit = request.batch_size)
            }
            if (page.isEmpty()) {
                break
            }
            val pageSize = page.size.toLong()
            batches.add(
                Batch.Builder()
                    .batch_range(
                        KeyRange.Builder()
                            .start(PostTransactionWorkDeadLetterCursor.encode(page.first()))
                            .end(PostTransactionWorkDeadLetterCursor.encode(page.last()))
                            .build(),
                    )
                    .scanned_record_count(pageSize)
                    .matching_record_count(pageSize)
                    .build(),
            )
            cursor = page.last()
        }
        return GetNextBatchRangeResponse.Builder().batches(batches).build()
    }

    override fun runBatch(request: RunBatchRequest): RunBatchResponse {
        val queueName = request.partition_name
        val startKey = PostTransactionWorkDeadLetterCursor.decode(requireNotNull(request.batch_range.start))
        val endKey = PostTransactionWorkDeadLetterCursor.decode(requireNotNull(request.batch_range.end))

        val reEnqueued = if (request.dry_run) {
            reEnqueuer.countInRange(queueName, startKey, endKey)
        } else {
            reEnqueuer.reEnqueueRange(queueName, startKey, endKey)
        }

        PostTransactionWorkReEnqueueBackfillMetric.record(
            queueName = queueName,
            dryRun = request.dry_run,
            count = reEnqueued,
        )
        return RunBatchResponse.Builder().build()
    }

    companion object {
        val BACKFILL_NAME: String = PostTransactionWorkReEnqueueDeadLettersBackfill::class.java.name
    }
}
