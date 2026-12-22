package com.faire.core.jobqueue.amazonsqs

import com.faire.core.jobqueue.ForSqsConsumerDispatch
import com.faire.core.jobqueue.amazonsqs.AmazonSqsInitializer.Companion.VISIBILITY_TIMEOUT_BUFFER_SECONDS
import com.faire.core.jobqueue.amazonsqs.AmazonSqsInitializer.Companion.VISIBILITY_TIMEOUT_SECONDS
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import jakarta.inject.Inject
import jakarta.inject.Singleton
import software.amazon.awssdk.services.sqs.SqsAsyncClient
import software.amazon.awssdk.services.sqs.SqsClient
import software.amazon.awssdk.services.sqs.model.ChangeMessageVisibilityRequest
import java.time.Duration
import java.util.Optional
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

private val logger = Logger.getLogger(ProductArea.JOBS)

@Singleton
internal class AmazonSqsLeaseExtender @Inject constructor(
    private val sqsClient: SqsClient,
    private val sqsAsyncClient: Optional<SqsAsyncClient>,
    @ForSqsConsumerDispatch private val scheduledExecutor: ScheduledExecutorService,
    private val clock: Clock,
) {
    /**
     * Schedules a task to extend the lease with an optional timeout.
     *
     * @param queueUrl The SQS queue URL
     * @param receiptHandle The message receipt handle
     * @param batchElapsed Time already elapsed processing earlier messages in the batch
     * @param timeoutSeconds Maximum time to extend the lease. 0 means no timeout (extend indefinitely).
     * @return A ScheduledFuture that can be cancelled to stop lease extension
     */
    fun scheduleTask(
        queueUrl: String,
        receiptHandle: String,
        batchElapsed: Duration,
        timeoutSeconds: Long = 0,
    ): ScheduledFuture<*> {
        val startTimeMillis = clock.currentTimeMillis()
        val savedLoggingContext = LoggingMdc.saveLoggingContext()

        val extendLeaseTask: () -> Unit = {
            LoggingMdc.withSavedLoggingContext(savedLoggingContext) {
                val elapsedSeconds = (clock.currentTimeMillis() - startTimeMillis) / 1000

                if (timeoutSeconds > 0 && elapsedSeconds >= timeoutSeconds) {
                    // Timeout reached - stop extending the lease
                    logger.warn(
                        "Job execution timed out after ${elapsedSeconds}s (timeout: ${timeoutSeconds}s). Lease won't be extended.",
                    )
                } else {
                    // All queues are configured with visibility timeout, so just before that
                    // expires, the lease needs to be extended if the job is still running.
                    logger.info("SQS job is still running, extending lease")
                    // We don't use async clients in tests.
                    if (sqsAsyncClient.isPresent) {
                        sqsAsyncClient.get().changeMessageVisibility(
                            ChangeMessageVisibilityRequest.builder()
                                .queueUrl(queueUrl)
                                .receiptHandle(receiptHandle)
                                .visibilityTimeout(VISIBILITY_TIMEOUT_SECONDS)
                                .build(),
                        )
                    } else {
                        sqsClient.changeMessageVisibility(
                            ChangeMessageVisibilityRequest.builder()
                                .queueUrl(queueUrl)
                                .receiptHandle(receiptHandle)
                                .visibilityTimeout(VISIBILITY_TIMEOUT_SECONDS)
                                .build(),
                        )
                    }
                }
            }
        }
        // If this is not the first job in the batch, previous jobs will have taken some time already.
        // Extend the lease sooner to account for this.
        // Extend slightly before the visibility timeout to avoid any chance of races.
        val initialDelay = VISIBILITY_TIMEOUT_SECONDS - batchElapsed.seconds - VISIBILITY_TIMEOUT_BUFFER_SECONDS
        // Maintain the not-visible state on the message.
        return scheduledExecutor.scheduleAtFixedRate(
            extendLeaseTask,
            initialDelay.coerceAtLeast(0),
            VISIBILITY_TIMEOUT_SECONDS - VISIBILITY_TIMEOUT_BUFFER_SECONDS,
            TimeUnit.SECONDS,
        )
    }
}
