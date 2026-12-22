package com.faire.core.jobqueue.amazonsqs

import com.faire.cluster.leasing.LeaseManager
import com.faire.cluster.leasing.LeasePool
import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey
import com.faire.core.env.Env
import com.faire.core.executors.FaireExecutors
import com.faire.core.jobqueue.AllJobHandlers
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumer.Companion.TAG_JOB_PRIORITY
import com.faire.core.jobqueue.amazonsqs.metrics.JobLeaseCountMetric
import com.faire.core.logging.Logger
import com.faire.core.logging.ProductAreaTagProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.settings.JobSettings
import com.faire.settings.Settings
import com.google.common.base.Stopwatch
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton
import software.amazon.awssdk.services.sqs.SqsClient
import software.amazon.awssdk.services.sqs.model.CreateQueueRequest
import software.amazon.awssdk.services.sqs.model.GetQueueAttributesRequest
import software.amazon.awssdk.services.sqs.model.ListQueueTagsRequest
import software.amazon.awssdk.services.sqs.model.QueueAttributeName.MESSAGE_RETENTION_PERIOD
import software.amazon.awssdk.services.sqs.model.QueueAttributeName.QUEUE_ARN
import software.amazon.awssdk.services.sqs.model.QueueAttributeName.REDRIVE_POLICY
import software.amazon.awssdk.services.sqs.model.QueueAttributeName.VISIBILITY_TIMEOUT
import software.amazon.awssdk.services.sqs.model.SetQueueAttributesRequest
import software.amazon.awssdk.services.sqs.model.TagQueueRequest
import java.util.concurrent.ExecutorService
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
internal annotation class JobWorkerPool

private val logger = Logger.getLogger(ProductArea.JOBS)

private const val SQS_DEADLETTER_RETENTION = 14 * 24 * 60 * 60 // seconds (SQS max is 14 days)

private const val LEASED_JOB_MULTIPLICITY = 5

/**
 * _AWS SimpleQueueService_ allows up to 5 tagging actions per second per account.
 *
 * https://docs.aws.amazon.com/AWSSimpleQueueService/latest/SQSDeveloperGuide/quotas-queues.html
 */
private const val SQS_TPS = 5

/** How many milliseconds to wait before checking for SQS queue URLs again. */
private const val SQS_CHECK_INTERVAL_MS = 1000L

@Singleton
internal class AmazonSqsInitializer @Inject constructor(
    private val queueConfigs: MutableMap<Class<out MqJob>, AmazonSqsQueueConfig<*>>,
    private val jobsDynamicConfigProvider: JobsDynamicConfigProvider,
    private val sqsClient: SqsClient,
    @ForSqsConsumers private val allJobHandlers: AllJobHandlers,
    @ForSqsConsumers private val executorService: ExecutorService,
    @JobWorkerPool private val jobWorkerPool: ExecutorService,
    private val consumerFactory: AmazonSqsConsumer.Factory,
    private val faireExecutors: FaireExecutors,
    private val clock: Clock,
    private val leaseManager: LeaseManager,
    private val settings: Settings,
    private val env: Env,
    configVars: ConfigVars,
) {
    private val consumers: MutableMap<AmazonSqsQueueConfig<*>, MutableList<AmazonSqsConsumer>> = mutableMapOf()

    private val leasePools: MutableMap<AmazonSqsQueueConfig<*>, LeasePool> = mutableMapOf()

    /** Global limit on max consumers for a queue, overriding per-queue configs. */
    private val maxConsumers = if (jobWorkerPool is ThreadPoolExecutor) {
        val maxParallelWorkers = configVars.getIntOrNull(CoreConfigKey.JOBS_WORKER_MAX_PARALLEL)
            ?: (jobWorkerPool.maximumPoolSize / 2)
        maxParallelWorkers.coerceAtLeast(1)
    } else {
        0
    }

    /**
     * Creates all queues.
     *
     * This is safe to run as often as needed to make sure the queues exist. To achieve this idempotency, queues are
     * created without tags or properties as defining them during creation can fail if the queue exists with differing
     * properties or tags. See [tagQueues] for tagging.
     *
     * Stale queues are *not* cleaned up.
     */
    fun createQueues(envName: String, serviceName: String) {
        val executor = faireExecutors.newFixedThreadPool(
            "sqs-init",
            20,
        )
        try {
            val stopwatch = Stopwatch.createStarted()
            queueConfigs.values
                .map { config ->
                    executor.submit { createQueue(config, serviceName, envName) }
                }
                .forEach { it.get() }
            logger.info("Created ${queueConfigs.size} SQS queues in $stopwatch")
        } catch (th: Throwable) {
            logger.error(th, "Failed to create SQS queues")
            throw th
        } finally {
            executor.shutdown()
        }
    }

    /** Creates the primary queue and its deadletter queue. */
    private fun createQueue(
        config: AmazonSqsQueueConfig<*>,
        serviceName: String,
        envName: String,
    ) {
        // Create the dead letter queue for when jobs fail too many times.
        val deadLetterQueueName = queueName(config, serviceName, envName, deadLetter = true)
        val createDeadletterResponse = sqsClient.createQueue(
            CreateQueueRequest.builder()
                .queueName(deadLetterQueueName)
                .attributes(mapOf(MESSAGE_RETENTION_PERIOD to SQS_DEADLETTER_RETENTION.toString()))
                .build(),
        )
        config.deadLetterQueueUrl = createDeadletterResponse.queueUrl()

        val deadLetterAttributes = sqsClient.getQueueAttributes(
            GetQueueAttributesRequest.builder()
                .queueUrl(createDeadletterResponse.queueUrl())
                .attributeNames(QUEUE_ARN)
                .build(),
        )
        val deadLetterArn = deadLetterAttributes.attributes()[QUEUE_ARN]

        // Create the primary queue.
        val queueName = queueName(config, serviceName, envName, deadLetter = false)
        val createQueueResponse = sqsClient.createQueue(
            CreateQueueRequest.builder()
                .queueName(queueName)
                .build(),
        )
        config.queueUrl = createQueueResponse.queueUrl()

        sqsClient.setQueueAttributes(
            SetQueueAttributesRequest.builder()
                .queueUrl(createQueueResponse.queueUrl())
                .attributes(
                    mapOf(
                        REDRIVE_POLICY to
                            "{\"deadLetterTargetArn\":\"$deadLetterArn\"," +
                            "\"maxReceiveCount\":${config.maxAttempts}}",
                        VISIBILITY_TIMEOUT to VISIBILITY_TIMEOUT_SECONDS.toString(),
                        MESSAGE_RETENTION_PERIOD to config.messageRetentionSeconds.toString(),
                    ),
                )
                .build(),
        )

        logger.info("Created SQS queues `$queueName` and `$deadLetterQueueName`")
    }

    /**
     * Tags all queues.
     *
     * This method uses a naive rate limiter and should only be called from the worker leader (the rate limit for SQS
     * tagging is quite low so there is no point to have more concurrency anyway). In the worst case (when all queues need
     * new tags), this method will take a while to finish, so be careful not to block on it. If run in a thread, this
     * method will be easy to interrupt as it is mostly in I/O or sleep.
     *
     * This is safe to call even before [createQueues] has finished, in which case it will retry not-yet-created queues.
     *
     * Stale tags are *not* cleaned up.
     */
    fun tagQueues(envName: String, serviceName: String) {
        // An *ordered* set of [SingleQueue] so that we can push failed queues to the back.
        val queuesToTag = LinkedHashSet(
            queueConfigs.values.flatMap {
                listOf(SingleQueue(it, deadLetter = true), SingleQueue(it, deadLetter = false))
            },
        )

        fun popFirstQueueToTag(): SingleQueue? {
            while (queuesToTag.isNotEmpty()) {
                val q = queuesToTag.firstOrNull { it.url() != null }
                if (q == null) {
                    // Wait a while before checking again so queues can get created.
                    clock.sleep(SQS_CHECK_INTERVAL_MS)
                    continue
                } else {
                    // Unconditionally pop the queue from the set, but only return if its tags need updated.
                    queuesToTag.remove(q)
                    if (!checkQueueTags(q.url()!!, q.tags(serviceName, envName))) return q
                }
            }
            return null
        }

        val stopwatch = Stopwatch.createStarted()
        var taggedQueues = 0
        val totalQueues = queuesToTag.size
        while (queuesToTag.isNotEmpty()) {
            val q = popFirstQueueToTag() ?: break
            val tags = q.tags(serviceName, envName)
            try {
                sqsClient.tagQueue(TagQueueRequest.builder().queueUrl(q.url()).tags(tags).build())
                logger.info("Updated tags for SQS queue ${q.url()}")
                taggedQueues++
            } catch (th: Throwable) {
                // This should not happen with rate limiting. Log and try again later.
                logger.error(th, "Failed to tag an SQS queue", metadata = tags)
                queuesToTag.add(q)
            }
            // This is a rudimentary rate limiter so that we don't tag more than SQS_TPS per second.
            clock.sleep(1000L / SQS_TPS)
        }
        logger.info("Tagged $taggedQueues SQS queues in $stopwatch (${totalQueues - taggedQueues} already up to date)")
    }

    /** Returns true if the queue's tags are all up to date (no need to update). */
    private fun checkQueueTags(queueUrl: String, desiredTags: Map<String, String>): Boolean {
        val response = try {
            sqsClient.listQueueTags(ListQueueTagsRequest.builder().queueUrl(queueUrl).build())
        } catch (th: Throwable) {
            logger.error(th, "Failed to list tags for $queueUrl")
            // Return false to be safe; it is better to waste some work than miss a queue.
            return false
        }
        val gotTags = response.tags() ?: return false
        // We want desiredTags to be a subset of gotTags.
        return desiredTags.all { gotTags[it.key] == it.value }
    }

    // TODO(vikrem): Remove this and change to adjusting consumer counts when leases are working
    fun startConsumers() {
        for (config in queueConfigs.values) {
            // Queues managed by leasing are spun up/down by the lifecycle listener, not directly started here.
            if (queueUsesLeases(config)) {
                logger.info("Skipping consumer startup for [queue=${config.queueName}], it is a leased queue")
                continue
            }
            // Queues installed in publish-only mode are intentionally not consumed: the config
            // remains in queueConfigs so RealJobPublisher can resolve the queue for routing
            // publishes, but no consumer should be started. The flag is set by
            // AmazonSqsQueueConfig.Builder.buildPublishOnlyModule.
            if (config.publishOnly) {
                logger.info("Skipping consumer startup for [queue=${config.queueName}], publish-only mode")
                continue
            }
            val requestedConsumerCount = when (val consumerCount = config.consumerCount) {
                is ConsumerCount.PerWorker -> consumerCount.count
                is ConsumerCount.PerServiceGroup ->
                    throw IllegalStateException("queueUsesLeases() should always be true if count is configured per cluster")
            }

            // At bind time we made sure the message type is compatible with the handler.
            val handler = allJobHandlers.getValue(config.queueName)

            val numConsumers: Int = if (maxConsumers in 1..<requestedConsumerCount) {
                logger.info(
                    "clamping maximum consumers for queue",
                    mapOf("queue" to config.queueName, "requested" to requestedConsumerCount, "max" to maxConsumers),
                )
                maxConsumers
            } else {
                requestedConsumerCount
            }

            repeat(numConsumers) {
                val consumer = consumerFactory.get(config, handler)
                consumers.getOrPut(config) { mutableListOf() }.add(consumer)
                executorService.submit {
                    consumer.run()
                }
            }
        }
    }

    fun resizeLeasedQueueConsumers() {
        for ((_, config) in queueConfigs) {
            if (!queueUsesLeases(config)) {
                continue
            }
            // Same publish-only skip as startConsumers(): publish-only queues have no handler.
            if (config.publishOnly) {
                continue
            }

            val desiredPoolSize: Int = settings.get(JobSettings.CONSUMER_COUNT_FOR_QUEUE_OVERRIDE)[config.queueName]
                ?: when (val consumerCount = config.consumerCount) {
                    is ConsumerCount.PerServiceGroup ->
                        (consumerCount.count * jobsDynamicConfigProvider.leasedJobPoolScalePercent() / 100).coerceAtLeast(1)
                    is ConsumerCount.PerWorker -> consumerCount.count * LEASED_JOB_MULTIPLICITY
                }

            JobLeaseCountMetric.record(
                desiredPoolSize,
                JobLeaseCountMetric.Labels.QUEUE_NAME withValue config.queueName,
            )

            var leasePool = leasePools.getOrPut(config) {
                leaseManager.createLeasePool(
                    SqsLeaseDomain.forQueue(config.queueName, env),
                    desiredPoolSize,
                )
            }

            if (leasePool.size != desiredPoolSize) {
                logger.info("Lease pool ${leasePool.domain} resizing from ${leasePool.size} to $desiredPoolSize")

                leasePool = leaseManager.resizePool(leasePool, desiredPoolSize)
                leasePools[config] = leasePool
            }

            val ourLeasesSize = leasePool.getLeases().ourLeases.size
            val queueConfig = queueConfigs.values.firstOrNull { it.queueName == config.queueName } ?: return
            val queueConsumers = consumers.getOrPut(queueConfig) { mutableListOf() }
            val diff = ourLeasesSize - queueConsumers.size
            if (diff == 0) { // No adjustment necessary
                continue
            }
            logger.info("Adjusting [queue=${config.queueName}] consumers from ${queueConsumers.size} to $ourLeasesSize")

            val handlerProvider = allJobHandlers[queueConfig.queueName]

            // Handle positive adjustment, if any
            repeat(diff) {
                val newConsumer = consumerFactory.get(queueConfig, handlerProvider)
                queueConsumers.add(newConsumer)
                executorService.submit {
                    newConsumer.run()
                }
            }

            // Handle negative adjustment, if any
            repeat(-diff) {
                queueConsumers.removeLast().stop()
            }
        }
    }

    private fun queueUsesLeases(config: AmazonSqsQueueConfig<*>): Boolean {
        return jobsDynamicConfigProvider.forceJobLeasing() ||
            jobsDynamicConfigProvider.isJobUsingLeases(config.queueName) ||
            config.consumerCount is ConsumerCount.PerServiceGroup
    }

    fun stopConsumers() {
        logger.info("Stopping SQS consumers")
        for (consumer in consumers.values.flatten()) {
            consumer.stop()
        }
        executorService.shutdown()
        jobWorkerPool.shutdown()

        logger.info("Awaiting termination of SQS consumers")
        executorService.awaitTermination(10, TimeUnit.SECONDS)

        logger.info("Forcefully shutting down SQS consumers")
        executorService.shutdownNow()
        jobWorkerPool.shutdownNow()

        logger.info("SQS consumers shut down")
    }

    private fun queueName(
        config: AmazonSqsQueueConfig<*>,
        serviceName: String,
        envName: String,
        deadLetter: Boolean,
    ): String {
        val deadLetterSuffix = if (deadLetter) SQS_DEADLETTER_SUFFIX else ""
        return "${serviceName}_${envName}_${config.queueName}$deadLetterSuffix"
    }

    private data class SingleQueue(val config: AmazonSqsQueueConfig<*>, val deadLetter: Boolean) {
        fun url(): String? = if (deadLetter) config.deadLetterQueueUrl else config.queueUrl

        fun tags(serviceName: String, envName: String): Map<String, String> {
            val annotations = config.handlerClass.getAnnotation(TagProductArea::class.java)
            if (annotations == null) { // defensive check
                logger.error("Queue ${config.queueName} for Service $serviceName is missing a Product Area!")
            }
            return mapOf(
                TAG_NAME to config.queueName,
                TAG_SERVICE to serviceName,
                TAG_ENV to envName,
                TAG_IS_DEADLETTER to deadLetter.toString(),
                TAG_DEPARTMENT to "engineering",
                TAG_JOB_PRIORITY to config.priority.toString(),
            ) + (annotations?.area?.let { ProductAreaTagProvider.of(it) }?.tags ?: mapOf())
        }
    }

    companion object {
        internal const val VISIBILITY_TIMEOUT_SECONDS = 120

        /** How many seconds before visibility timeout expires to bump it forward, to account for network delays, etc. */
        internal const val VISIBILITY_TIMEOUT_BUFFER_SECONDS = 15L

        const val SQS_DEADLETTER_SUFFIX = "_dlq"

        internal const val TAG_DEPARTMENT = "department"
        internal const val TAG_ENV = "Environment"
        internal const val TAG_IS_DEADLETTER = "is_deadletter"
        internal const val TAG_NAME = "Name"
        internal const val TAG_SERVICE = "Service"
    }
}
