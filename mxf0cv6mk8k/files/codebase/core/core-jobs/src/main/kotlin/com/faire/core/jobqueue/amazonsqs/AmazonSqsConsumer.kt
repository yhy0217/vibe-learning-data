package com.faire.core.jobqueue.amazonsqs

import com.faire.common.DateTimes
import com.faire.common.Randoms
import com.faire.common.abbreviate
import com.faire.core.common.toExceptionType
import com.faire.core.encode.Decoder
import com.faire.core.encode.Encoder.Companion.CONTENT_ENCODING
import com.faire.core.inject.seedMapEntry
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobHandler.DeadLetterMetricTags
import com.faire.core.jobqueue.JobHandlerProvider
import com.faire.core.jobqueue.JobHandlerScopedRunner
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.JobTicket
import com.faire.core.jobqueue.JobTicketMaster
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.RunState
import com.faire.core.jobqueue.amazons3.S3JobUploader
import com.faire.core.jobqueue.amazons3.S3JobUploader.Companion.STORED_IN_S3
import com.faire.core.jobqueue.amazonsqs.AmazonSqsInitializer.Companion.VISIBILITY_TIMEOUT_SECONDS
import com.faire.core.jobqueue.amazonsqs.metrics.DeadLetterHitsMetric
import com.faire.core.jobqueue.amazonsqs.metrics.DiscardedJobMetric
import com.faire.core.jobqueue.amazonsqs.metrics.DiscardedJobMetric.Labels
import com.faire.core.jobqueue.amazonsqs.metrics.JobTimeoutHitsMetric
import com.faire.core.jobqueue.amazonsqs.metrics.MessageHandlerHitsMetric
import com.faire.core.jobqueue.amazonsqs.metrics.MessageHandlerHitsMetric.ErrorTypeLabel
import com.faire.core.jobqueue.amazonsqs.metrics.MessageHandlerMetric
import com.faire.core.jobqueue.amazonsqs.metrics.MessageTimeInQueueMetric
import com.faire.core.jobqueue.amazonsqs.metrics.MessageTimeInQueueSloMetric
import com.faire.core.jobqueue.amazonsqs.metrics.RootWorkloadMessageHandlerHitsMetric
import com.faire.core.logging.LogLevel
import com.faire.core.logging.LogMetadataKeys.ExceptionType
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.LoggingMdc.JOB_CLASS_NAME_KEY
import com.faire.core.logging.LoggingMdc.JOB_QUEUE_NAME_KEY
import com.faire.core.logging.LoggingMdc.PARENT_OPERATION_ID_KEY
import com.faire.core.logging.LoggingMdc.PARENT_OPERATION_TYPE_KEY
import com.faire.core.logging.ProductAreaTagProvider
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.Invariant
import com.faire.core.observability.metrics.toMetricLabels
import com.faire.core.observability.metrics.withLabelsFrom
import com.faire.core.time.Clock
import com.faire.core.tracing.annotate
import com.faire.core.tracing.operation
import com.faire.core.tracing.setError
import com.faire.core.tracing.trace
import com.faire.settings.JobSettings
import com.faire.settings.Settings
import com.google.common.base.Stopwatch
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import com.google.inject.Key
import com.google.inject.assistedinject.Assisted
import datadog.trace.api.DDSpanTypes
import datadog.trace.api.DDTags
import io.opentracing.Span
import io.opentracing.Tracer
import jakarta.inject.Inject
import org.jetbrains.annotations.VisibleForTesting
import software.amazon.awssdk.services.sqs.SqsClient
import software.amazon.awssdk.services.sqs.model.ChangeMessageVisibilityBatchRequest
import software.amazon.awssdk.services.sqs.model.ChangeMessageVisibilityBatchRequestEntry
import software.amazon.awssdk.services.sqs.model.ChangeMessageVisibilityRequest
import software.amazon.awssdk.services.sqs.model.Message
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName.SENT_TIMESTAMP
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest
import java.time.Duration
import java.util.Optional
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

private val logger = Logger.getLogger(ProductArea.JOBS)

/** A real job consumer for some SQS queue. */
internal class AmazonSqsConsumer @Inject constructor(
    private val sqsClient: SqsClient,
    private val gson: Gson,
    private val tracer: Tracer,
    private val randoms: Randoms,
    private val jobsDynamicConfigProvider: JobsDynamicConfigProvider,
    private val jobTicketMaster: JobTicketMaster,
    @Assisted private val config: AmazonSqsQueueConfig<*>,
    @Assisted private val handlerProvider: JobHandlerProvider<MqJob>,
    private val decoders: MutableMap<String, Decoder>,
    private val s3JobUploader: S3JobUploader,
    private val clock: Clock,
    @JobWorkerPool private val workerExecutor: ExecutorService,
    private val jobHandlerScopedRunner: JobHandlerScopedRunner,
    private val messageDeleter: AmazonSqsMessageDeleter,
    private val leaseExtender: AmazonSqsLeaseExtender,
    private val settings: Settings,
    private val invariantFactory: Invariant.Factory,
) {
    private val invariant = invariantFactory.create(logger)

    @Volatile
    private var running = true

    // Starting at max batch size is more likely to timeout.
    // We want to start with multiple to get a better idea of the average time per task.
    @VisibleForTesting
    var batchSize = MAX_BATCH_SIZE / 2

    // Job ownership/responsibility is annotated on the handler (class or interface method). We enforce this annotation
    // on all job handlers via [com.faire.detekt.internal.rules.IngressMissingProductArea].
    private val productArea: ProductArea by lazy {
        JobHandlerProductAreaResolver.resolve(handlerProvider.jobHandlerKlass)
    }

    fun run() {
        logger.info("SQS consumer started for ${config.queueName}")
        while (running) {
            try {
                runOnce()
            } catch (th: Throwable) {
                logger.error(th, "SQS consumer loop threw an exception")
            }
        }
        logger.info("SQS consumer stopped for ${config.queueName}")
    }

    @VisibleForTesting
    fun runOnce() {
        if (jobsDynamicConfigProvider.isConsumerDisabled(config.queueName)) {
            logger.info("Skipping consuming disabled job queue ${config.queueName}")
            clock.sleep(20_000)
            return
        }

        val messages = try {
            // Wait as long as possible for new messages to reduce number of calls, which reduces cost.
            receiveMessages()
        } catch (ex: Exception) {
            if (!running) {
                return
            }
            logger.warn(ex, "SQS receive failed, retrying in 5s")
            clock.sleep(5_000)
            return
        }

        handleMessages(messages)
    }

    @VisibleForTesting
    fun receiveMessages(): List<Message> {
        return sqsClient.receiveMessage(
            ReceiveMessageRequest.builder()
                .messageSystemAttributeNames(MessageSystemAttributeName.ALL)
                .messageAttributeNames("All")
                .queueUrl(config.queueUrl)
                .waitTimeSeconds(MAX_RECEIVE_WAIT_TIME_SECONDS)
                .maxNumberOfMessages(batchSize.coerceAtMost(config.maxMessagesPerReceive))
                .build(),
        ).messages()
    }

    private fun handleMessages(messages: List<Message>) {
        val batchStopwatch = clock.createStopwatch()
        var messagesHandled = 0
        for (message in messages) {
            if (!running) {
                break
            }

            // Basic rate limiting by adding a delay between messages processed.
            if (config.messageDelayMillis > 0 && config.consumerCount.count == 1) {
                clock.sleep(config.messageDelayMillis)
            }

            // Someone else likely picked up the rest of the messages in the batch if
            // we didn't process them in time so don't process them.
            // Add 5 second buffer just to give us time to extend the visibility if we do process it.
            if (batchStopwatch.elapsed() > Duration.ofSeconds(VISIBILITY_TIMEOUT_SECONDS - 5L)) {
                logger.warn(
                    "SQS consumer exceeded timeout of $VISIBILITY_TIMEOUT_SECONDS seconds [queue=${config.queueName}]",
                )
                break
            }

            handleMessage(message, batchStopwatch)
            messagesHandled++
        }

        if (!running && messagesHandled < messages.size) {
            // This pod is shutting down, so release the leases on messages we received already but haven't processed.
            // This way another pod can handle them immediately, instead of waiting for the visibility timeout.
            val messagesToLetGo = messages.drop(messagesHandled)
            val batchRequestEntries = messagesToLetGo.mapIndexed { id, message ->
                ChangeMessageVisibilityBatchRequestEntry.builder()
                    .receiptHandle(message.receiptHandle())
                    .id(id.toString())
                    // Delay for a second so other consumers in this pod don't pick it up before they receive the stop signal.
                    .visibilityTimeout(1)
                    .build()
            }

            val messageIds = messagesToLetGo.map { it.messageId() }
            logger.info("Releasing leases for jobs due to shutdown. Message IDs: $messageIds")

            sqsClient.changeMessageVisibilityBatch(
                ChangeMessageVisibilityBatchRequest.builder()
                    .queueUrl(config.queueUrl)
                    .entries(batchRequestEntries)
                    .build(),
            )
            return
        }

        // Adjust batch size to aim for the next batch to take half of the visibility timeout
        if (messagesHandled == 0) return
        val averageTime = (batchStopwatch.elapsed(TimeUnit.SECONDS) / messagesHandled)
            .toInt()
            .coerceAtLeast(1)
        batchSize = (VISIBILITY_TIMEOUT_SECONDS / 2 / averageTime).coerceIn(1..config.maxMessagesPerReceive)
    }

    @VisibleForTesting
    fun handleMessage(message: Message, batchStopwatch: Stopwatch): JobRun {
        var ticket: JobTicket? = null
        var ticketParseError: IllegalArgumentException? = null
        try {
            ticket = JobTicket.fromMetadata(message.messageAttributes(), invariant)
        } catch (e: IllegalArgumentException) {
            ticketParseError = e
        }
        val pop = message.messageAttributes()[JobPublisher.PARENT_OPERATION_ID_HEADER_NAME]?.stringValue()
        val popt = message.messageAttributes()[JobPublisher.PARENT_OPERATION_TYPE_HEADER_NAME]?.stringValue()
        val rootOperationId = message.messageAttributes()[JobPublisher.ROOT_OPERATION_ID_HEADER_NAME]?.stringValue()
        val rootOperationType = message.messageAttributes()[JobPublisher.ROOT_OPERATION_TYPE_HEADER_NAME]?.stringValue()
        val attempt = message.attributes()[APPROXIMATE_RECEIVE_COUNT]?.toInt() ?: 1
        val sentAtMillis = message.attributes()[SENT_TIMESTAMP]?.toLong() ?: 0L

        return LoggingMdc.operation(
            tracer,
            operation = OPT_MESSAGE_HANDLER,
            resource = config.queueName,
            rootOperationId = rootOperationId,
            rootOperationType = rootOperationType,
            productArea = ProductAreaTagProvider.of(productArea),
            context = mapOf(
                PARENT_OPERATION_ID_KEY to (pop ?: ""),
                PARENT_OPERATION_TYPE_KEY to (popt ?: ""),
                JOB_QUEUE_NAME_KEY to config.queueName,
                TAG_MESSAGE_ID to message.messageId(),
                TAG_MESSAGE_ATTEMPT to attempt,
                TAG_MESSAGE_ENQUEUED to sentAtMillis,
                JOB_CLASS_NAME_KEY to handlerProvider.jobHandlerName,
                TAG_JOB_TICKET to (ticket?.ticket ?: ""),
                TAG_JOB_PRIORITY to config.priority.name,
            ),
        ) { span ->
            span.setTag(DDTags.SPAN_TYPE, DDSpanTypes.MESSAGE_CONSUMER)
            val workloadAttribution = MessageHandlerBackfillAttributionResolver.resolve(
                rootOperationType = LoggingMdc.rootOperationType(),
                rootOperationId = rootOperationId,
                parentOperationType = popt,
            )

            // Measure time in queue from receipt to first processing attempt.
            if (attempt == 1 && sentAtMillis != 0L) {
                val consumeDelayMillis = clock.currentTimeMillis() - sentAtMillis
                val sloMillis = config.maximumAgeOfOldestJobSeconds * 1000

                MessageTimeInQueueMetric
                    .withLabelsFrom(productArea)
                    .record(
                        consumeDelayMillis,
                        MessageTimeInQueueMetric.Labels.JOB_NAME withValue handlerProvider.jobHandlerName,
                        MessageTimeInQueueMetric.Labels.QUEUE_NAME withValue config.queueName,
                        MessageTimeInQueueMetric.Labels.RESOURCE_NAME withValue config.queueName,
                    )

                MessageTimeInQueueSloMetric
                    .withLabelsFrom(productArea)
                    .record(
                        consumeDelayMillis.toDouble() / sloMillis,
                        MessageTimeInQueueSloMetric.Labels.JOB_NAME withValue handlerProvider.jobHandlerName,
                        MessageTimeInQueueSloMetric.Labels.QUEUE_NAME withValue config.queueName,
                        MessageTimeInQueueSloMetric.Labels.RESOURCE_NAME withValue config.queueName,
                    )
            }
            val stopwatch = Stopwatch.createStarted()

            // Parse the job from the message.
            var job: MqJob? = null

            var jobRun = try {
                val now = clock.currentDateTime()
                val age = org.joda.time.Duration(DateTimes.fromMillis(sentAtMillis), now)
                if (ticketParseError != null) {
                    JobRun.abort("Malformed job ticket metadata: ${ticketParseError.message}", ticketParseError)
                } else if (config.discardPolicy.shouldDiscard(MessageWrapper(age))) {
                    DiscardedJobMetric.increment(
                        Labels.DISCARD_POLICY withValue config.discardPolicy::class,
                        Labels.QUEUE withValue config.queueName,
                    )
                    JobRun.skip("message is too old")
                } else if (jobsDynamicConfigProvider.isJobDisabled(message.messageId())) {
                    JobRun.abort(JobCancelledException())
                } else if (ticket != null && !jobTicketMaster.jobReadyToRun(ticket)) {
                    // Unready ticketed jobs.
                    if (attempt == 1 || // We would like to at least retry once even if we sacrifice a deletion attempt.
                        attempt <= config.maxAttempts - settings.get(JobSettings.TICKETED_JOBS_DELETION_ATTEMPTS)
                    ) {
                        val minDelay = if (attempt == 1) {
                            jobTicketMaster.notReadyRetryDelay(ticket)
                        } else {
                            Duration.ZERO
                        }
                        JobRun.tryLater("Ticketed job not ready to run for ticket $ticket", duration = minDelay)
                    } else {
                        JobRun.skip("Ticketed job incomplete as the transaction was likely rolled back for ticket $ticket")
                    }
                } else {
                    // Get the timeout for this queue (0 means no timeout)
                    val timeoutSeconds = jobsDynamicConfigProvider.getJobTimeoutSeconds(config.queueName)

                    // Maintain a lease on the message while processing it.
                    withLease(message, batchStopwatch, timeoutSeconds) {
                        val handler = handlerProvider.get()

                        try {
                            // getJob will return non-null or throw an exception so we know job is non-null inside this try block
                            job = getJob(message, span)

                            span.annotate(TAG_JOB_DESCRIPTION, job.description().abbreviate(1000))
                            for ((key, value) in job.loggingMdcContext) {
                                span.annotate(key, value)
                            }

                            // Save MDC so we can capture it in Callable for later use.
                            val mdc = LoggingMdc.saveLoggingContext()
                            val processJobCallable = Callable {
                                LoggingMdc.withSavedLoggingContext(mdc) {
                                    tracer.trace(OPT_JOB_RUN, resource = handlerProvider.jobHandlerName, parent = span) {
                                        jobHandlerScopedRunner.runWithContextSeed(
                                            job = job,
                                            handler = handler,
                                            contextSpecificActionScopeSeed = ticketSeedMap(ticket),
                                        ) {
                                            handler.handle(job)
                                        }
                                    }
                                }
                            }
                            if (jobsDynamicConfigProvider.isQueueHighPriority(config.queueName)) {
                                // High-priority jobs run synchronously; they cannot be interrupted,
                                // but will timeout via lease expiration if they exceed the timeout.
                                processJobCallable.call()
                            } else {
                                val future = workerExecutor.submit(processJobCallable)
                                try {
                                    if (timeoutSeconds > 0) {
                                        future.get(timeoutSeconds, TimeUnit.SECONDS)
                                    } else {
                                        future.get()
                                    }
                                } catch (_: TimeoutException) {
                                    future.cancel(true) // Interrupt the thread
                                    throw JobTimeoutException(
                                        "Job execution timed out after ${timeoutSeconds}s",
                                    )
                                } catch (ee: ExecutionException) {
                                    throw ee.cause ?: ee
                                }
                            }
                        } catch (e: JsonSyntaxException) {
                            JobRun.abort("invalid job definition", e)
                        } catch (e: JobHandler.AbortJobException) {
                            JobRun.abort(e.message, e.cause)
                        } catch (e: JobHandler.SkipJobException) {
                            JobRun.skip(e.message)
                        } catch (e: JobTimeoutException) {
                            logger.warn(e, "Job execution timed out [queue=${config.queueName}]")
                            JobTimeoutHitsMetric
                                .withLabelsFrom(productArea)
                                .increment(
                                    JobTimeoutHitsMetric.Labels.JOB_NAME withValue handlerProvider.jobHandlerName,
                                    JobTimeoutHitsMetric.Labels.QUEUE_NAME withValue config.queueName,
                                    JobTimeoutHitsMetric.Labels.QUEUE_PRIORITY withValue config.priority,
                                )
                            JobRun.retry("Job execution timed out", e)
                        } catch (ex: Throwable) {
                            // Assume we can recover from uncaught exceptions (new deploy, etc.).
                            JobRun.retry(ex)
                        }
                    }
                }
            } catch (ex: Exception) {
                JobRun.retry("unhandled exception during run", ex)
            }

            if (jobRun.state.retry) {
                // Note that we intentionally do NOT consider TICKETED_JOBS_DELETION_ATTEMPTS here as we have checked the JobRun
                // state first.
                if (attempt < config.maxAttempts) {
                    // We still have attempts remaining, retry the job.
                    val delaySeconds = retryLater(message, attempt, jobRun.minRetryDelaySeconds ?: 0)
                    span.annotate(TAG_JOB_RETRY_DELAY, delaySeconds)
                } else {
                    // We have retried this job as many times as configured. SQS will dead-letter it.
                    logger.warn("max attempts exceeded, job will be dead-lettered.")

                    var deadLetterMetricTags = DeadLetterMetricTags(
                        productArea = productArea,
                        jobPriority = config.priority,
                    )

                    if (job != null) {
                        try {
                            val handler = handlerProvider.get()

                            deadLetterMetricTags = handler.onDeadLettered(job!!, jobRun, deadLetterMetricTags)
                        } catch (ex: Exception) {
                            logger.warn(ex, "dead-letter handler threw exception")
                        } finally {
                            // Record metrics for dead letter hits to ensure that we can track dead-letter content.
                            DeadLetterHitsMetric.increment(
                                DeadLetterHitsMetric.Labels.JOB_NAME withValue handlerProvider.jobHandlerName,
                                DeadLetterHitsMetric.Labels.QUEUE_NAME withValue config.queueName,
                                DeadLetterHitsMetric.Labels.RESOURCE_NAME withValue config.queueName,
                                DeadLetterHitsMetric.Labels.QUEUE_PRIORITY withValue deadLetterMetricTags.jobPriority,
                                DeadLetterHitsMetric.Labels.IDENTIFIER withValue (deadLetterMetricTags.identifier ?: "n/a"),
                                *deadLetterMetricTags.productArea.toMetricLabels(),
                            )
                        }
                    } else {
                        logger.warn("could not call notify about dead-letter because job is null")
                    }
                    jobRun = JobRun.abort(jobRun.message, jobRun.cause)
                }
            } else {
                deleteMessage(message) // We're done, remove from the queue.
                if (ticket != null) {
                    jobTicketMaster.deleteTicket(ticket)
                }
            }

            // Mark job results in logging and span contexts.
            span.annotate(TAG_JOB_STATE, jobRun.state.name)
            span.annotate(TAG_JOB_RUN_MESSAGE, jobRun.message ?: "")

            if (jobRun.failed) {
                span.setError(jobRun.message, jobRun.cause)
            }

            val level = when (jobRun.state) {
                RunState.RETRY -> LogLevel.WARN
                RunState.ABORTED -> LogLevel.ERROR
                RunState.NOT_READY,
                RunState.SKIPPED,
                RunState.DONE,
                -> LogLevel.INFO
            }

            if (level.isMoreSpecificThan(LogLevel.WARN) || jobRun.message != null) {
                logger.log(
                    level,
                    jobRun.cause,
                    "job finished job.name=${handlerProvider.jobHandlerSimpleName} job.state=${jobRun.state}" +
                        if (jobRun.message != null) " job.message=${jobRun.message}" else "",
                )
            }

            // Record job resolutions.
            MessageHandlerHitsMetric
                .withLabelsFrom(productArea)
                .increment(
                    MessageHandlerHitsMetric.Labels.JOB_NAME withValue handlerProvider.jobHandlerName,
                    MessageHandlerHitsMetric.Labels.QUEUE_NAME withValue config.queueName,
                    MessageHandlerHitsMetric.Labels.ERROR withValue (jobRun.state == RunState.ABORTED || jobRun.cause != null),
                    MessageHandlerHitsMetric.Labels.ERROR_TYPE withValue getErrorTypeLabel(jobRun),
                    MessageHandlerHitsMetric.Labels.JOB_STATE withValue jobRun.state,
                    MessageHandlerHitsMetric.Labels.RESOURCE_NAME withValue config.queueName,
                    MessageHandlerHitsMetric.Labels.QUEUE_PRIORITY withValue config.priority,
                )

            if (workloadAttribution != null) {
                RootWorkloadMessageHandlerHitsMetric
                    .withLabelsFrom(productArea)
                    .increment(
                        RootWorkloadMessageHandlerHitsMetric.Labels.QUEUE_NAME withValue config.queueName,
                        RootWorkloadMessageHandlerHitsMetric.Labels.ROOT_TYPE withValue workloadAttribution.root.rootType,
                        RootWorkloadMessageHandlerHitsMetric.Labels.WORKLOAD withValue workloadAttribution.root.workloadName,
                        RootWorkloadMessageHandlerHitsMetric.Labels.PARENT_OPERATION_TYPE withValue
                            workloadAttribution.parentOperationType,
                        RootWorkloadMessageHandlerHitsMetric.Labels.JOB_STATE withValue jobRun.state,
                    )
            }

            // Measure time in processing.
            val elapsedSeconds = stopwatch.elapsed(TimeUnit.MILLISECONDS).toDouble() / 1000.0

            MessageHandlerMetric
                .withLabelsFrom(productArea)
                .record(
                    elapsedSeconds,
                    MessageHandlerMetric.Labels.JOB_NAME withValue handlerProvider.jobHandlerName,
                    MessageHandlerMetric.Labels.QUEUE_NAME withValue config.queueName,
                    MessageHandlerMetric.Labels.RESOURCE_NAME withValue config.queueName,
                )

            jobRun
        }
    }

    private fun getErrorTypeLabel(jobRun: JobRun): ErrorTypeLabel {
        if (!jobRun.failed) {
            return ErrorTypeLabel.UNKNOWN
        }
        val cause = jobRun.cause ?: return ErrorTypeLabel.UNKNOWN
        return when (cause.toExceptionType()) {
            ExceptionType.TRANSIENT -> ErrorTypeLabel.TRANSIENT
            ExceptionType.ERROR -> ErrorTypeLabel.ERROR
            ExceptionType.BUG -> ErrorTypeLabel.BUG
        }
    }

    private fun getJob(message: Message, span: Span): MqJob {
        val storedInS3 = message.messageAttributes()[STORED_IN_S3]?.stringValue()?.lowercase()
        val encoding = message.messageAttributes()[CONTENT_ENCODING]?.stringValue()

        var body = message.body()
        if (storedInS3 == "true") {
            body = s3JobUploader.download(body)
        }
        if (!encoding.isNullOrEmpty()) {
            val decoder = decoders[encoding]
                ?: throw Exception("could not decode message with unknown encoding: $encoding")
            body = decoder.decodeFromBase64String(body)
        }
        // Job data should be a control channel, so it should be reasonably safe capture for debugging.
        span.setTag(TAG_MESSAGE_BODY, body.abbreviate(64 * 1024))

        return gson.fromJson(body, config.jobClass)
    }

    private fun ticketSeedMap(ticket: JobTicket?): Map<Key<*>, Any> {
        if (ticket == null) {
            return mapOf()
        }
        return mapOf(
            seedMapEntry(Optional.of(ticket)),
        )
    }

    /**
     * Maintain a lease on the message (SQS not visible) for the block.
     *
     * @param timeoutSeconds Maximum time to extend the lease. 0 means no timeout.
     */
    private inline fun <R> withLease(
        message: Message,
        batchStopwatch: Stopwatch,
        timeoutSeconds: Long,
        block: () -> R,
    ): R {
        val task = leaseExtender.scheduleTask(
            config.queueUrl!!,
            message.receiptHandle(),
            batchStopwatch.elapsed(),
            timeoutSeconds,
        )
        try {
            return block()
        } finally {
            task.cancel(false)
        }
    }

    /** Asynchronously deletes the SQS message. */
    private fun deleteMessage(message: Message) {
        messageDeleter.deleteMessage(config.queueUrl!!, message.receiptHandle())
    }

    /** Retry the message later by setting its visibility to false. */
    private fun retryLater(message: Message, attempts: Int, minDelaySeconds: Int): Int {
        // Use either the exponential backoff or minimum configured delay (whichever is greater). This allows jobs that know
        // they shouldn't be retried right away to avoid a couple pointless spins at the bottom end of the backoff period.
        val delaySeconds = max(retryBackoff(attempts), minDelaySeconds)

        try {
            sqsClient.changeMessageVisibility(
                ChangeMessageVisibilityRequest.builder()
                    .queueUrl(config.queueUrl)
                    .receiptHandle(message.receiptHandle())
                    .visibilityTimeout(delaySeconds)
                    .build(),
            )
        } catch (th: Throwable) {
            logger.error(th, "could not set message visibility")
            return -1
        }
        return delaySeconds
    }

    // retryBackoff gives a time in seconds until the next attempt should be made.
    @VisibleForTesting
    internal fun retryBackoff(attempts: Int): Int {
        // Exponential backoff with jitter.
        val factor = if (attempts < 1) 0 else attempts - 1
        val base = min((delayMillisBase * 2.0.pow(factor)).toInt(), delayMillisMax)
        val backoff = base * (1 - jitterFactor) + randoms.nextLongBetween(0, (base * jitterFactor).toLong())

        return (backoff / 1000).toInt()
    }

    fun stop() {
        running = false
        jobTicketMaster.close()
    }

    interface Factory {
        fun get(config: AmazonSqsQueueConfig<*>, handlerProvider: JobHandlerProvider<MqJob>): AmazonSqsConsumer
    }

    companion object {
        private const val delayMillisBase = 5 * 1000 // ms
        private const val delayMillisMax = 1 * 60 * 60 * 1000 // ms
        private const val jitterFactor = 0.5

        /** The max receive wait time that SQS supports. */
        private const val MAX_RECEIVE_WAIT_TIME_SECONDS = 20

        /** The max number of messages SQS allows you to receive at once. */
        const val MAX_BATCH_SIZE = AmazonSqsQueueConfig.MAX_MESSAGES_PER_RECEIVE

        // Operation names:
        const val OPT_JOB_RUN = "job.run"
        const val OPT_MESSAGE_HANDLER = "message.handler"

        const val TAG_JOB_PRIORITY = "job_priority"

        // Do not use `job.*` as we have `job` in MDC already.
        const val TAG_JOB_STATE = "job_run.state"
        const val TAG_JOB_RETRY_DELAY = "job_run.retry-delay"
        private const val TAG_JOB_RUN_MESSAGE = "job_run.message"

        // Do not use `message.*` as `message` is the standard attribute for log message on Datadog, causing the nested
        // properties to be lifted to the top level.
        private const val TAG_JOB_DESCRIPTION = "job_message.description"
        private const val TAG_JOB_TICKET = "job_message.ticket"
        private val TAG_MESSAGE_ATTEMPT = JobHandler.TAG_MESSAGE_ATTEMPT
        const val TAG_MESSAGE_BODY = "job_message.body"
        private const val TAG_MESSAGE_ENQUEUED = "job_message.enqueued"
        private const val TAG_MESSAGE_ID = "job_message.id"
    }
}
