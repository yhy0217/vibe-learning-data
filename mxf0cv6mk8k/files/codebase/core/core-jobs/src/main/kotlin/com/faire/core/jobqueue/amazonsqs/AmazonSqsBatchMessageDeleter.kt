package com.faire.core.jobqueue.amazonsqs

import com.faire.common.concurrentMapOf
import com.faire.common.copyAndClear
import com.faire.core.jobqueue.ForSqsConsumerDispatch
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.ProductAreaTagProvider
import com.faire.core.logging.proto.ProductArea
import com.faire.core.tracing.operation
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okio.withLock
import software.amazon.awssdk.services.sqs.SqsAsyncClient
import software.amazon.awssdk.services.sqs.model.DeleteMessageBatchRequest
import software.amazon.awssdk.services.sqs.model.DeleteMessageBatchRequestEntry
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

private val logger = Logger.getLogger(ProductArea.JOBS)

// This is the limit of SQS API.
private const val BATCH_SIZE = 10

// TODO(robert.ma): This matches the v1 SDK, but we can probably increase it as the visibility timeout is 120s.
private const val BATCH_MAX_INTERVAL_MS = 1000L

private const val BATCH_DELETE_OPT = "job.batch_delete"

@Singleton
internal class AmazonSqsBatchMessageDeleter @Inject constructor(
    private val sqsAsyncClient: SqsAsyncClient,
    private val tracer: Tracer,
    @ForSqsConsumerDispatch private val scheduledExecutor: ScheduledExecutorService,
) : AmazonSqsMessageDeleter {
    private val deleterByQueue: ConcurrentHashMap<String, SingleQueueMessageDeleter> = concurrentMapOf()

    /**
     * Request a message to be deleted.
     *
     * This method always returns quickly. Most of the time, it only records the receipt handle into a buffer. If the
     * buffer is full, it will send out an *async* batch delete request (without waiting for the response); otherwise, a
     * background task will flush the buffer later.
     */
    override fun deleteMessage(queueUrl: String, receiptHandle: String) {
        val deleter = deleterByQueue.computeIfAbsent(queueUrl) { SingleQueueMessageDeleter(it) }
        deleter.delete(receiptHandle)
    }

    // TODO(robert.ma): We should probably have a `shutdown` method, which will be important when/if we increase
    // BATCH_MAX_INTERVAL_MS, but v1 SDK doesn't have one and works fine.

    /** A thread-safe batch message deleter for a single queue. */
    private inner class SingleQueueMessageDeleter(
        private val queueUrl: String,
    ) {
        // We aren't using `synchronizedList` because 1) we'd like to make critical regions more obvious and
        // 2) we'd like to avoid subtleties around iterators.
        private val receiptHandlesToDelete: MutableList<String> = mutableListOf()
        private var scheduledTask: ScheduledFuture<*>? = null
        private val lock: ReentrantLock = ReentrantLock()

        fun delete(receiptHandle: String) {
            val batch = lock.withLock {
                receiptHandlesToDelete.add(receiptHandle)
                if (receiptHandlesToDelete.size >= BATCH_SIZE) {
                    // We are going to flush now. Note the same re-entrant lock used by prepareToFlush.
                    prepareToFlush()
                } else {
                    // Not enough to flush; let's schedule and check back.
                    if (scheduledTask == null) {
                        scheduledTask = scheduledExecutor.schedule(this::flush, BATCH_MAX_INTERVAL_MS, TimeUnit.MILLISECONDS)
                    }
                    null
                }
            }
            if (batch != null) {
                deleteNow(batch)
            }
        }

        fun flush() {
            LoggingMdc.operation(
                tracer,
                operation = BATCH_DELETE_OPT,
                resource = queueUrl,
                productArea = ProductAreaTagProvider.of(ProductArea.JOBS),
                // This is intentional so we disconnect from the parent trace.
                isRootOperation = true,
            ) {
                val batch = prepareToFlush()
                if (batch.isNotEmpty()) {
                    deleteNow(batch)
                }
            }
        }

        private fun prepareToFlush(): List<String> {
            return lock.withLock {
                scheduledTask?.cancel(false)
                scheduledTask = null
                receiptHandlesToDelete.copyAndClear()
            }
        }

        private fun deleteNow(receiptHandles: List<String>) {
            // We shouldn't get more than the batch size, but just in case.
            receiptHandles.chunked(BATCH_SIZE) { batch ->
                val request = DeleteMessageBatchRequest.builder()
                    .queueUrl(queueUrl)
                    .entries(
                        batch.mapIndexed { index, handle ->
                            // Both fields are required. The id field only needs to be unique within the request.
                            // We CANNOT use the receipt handle as ID because handles can be up to 1KB long while ID is only 80B.
                            DeleteMessageBatchRequestEntry.builder().id(index.toString()).receiptHandle(handle).build()
                        },
                    )
                    .build()
                sqsAsyncClient.deleteMessageBatch(request).exceptionally { e ->
                    logger.error(e, "Failed to delete SQS job [queue=$queueUrl]")
                    // TODO(robert.ma): We don't retry in v1 API (jobs are generally idempotent), but we can here. Shall we?
                    null
                }
            }
        }
    }
}
