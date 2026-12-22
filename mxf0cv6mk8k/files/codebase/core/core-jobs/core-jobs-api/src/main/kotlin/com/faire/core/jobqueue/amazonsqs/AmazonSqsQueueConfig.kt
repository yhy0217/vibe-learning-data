package com.faire.core.jobqueue.amazonsqs

import com.faire.common.toJodaDuration
import com.faire.core.inject.typeLiteral
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobsPendingPublishPreprocessor
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.google.inject.Binder
import com.google.inject.TypeLiteral
import com.google.inject.binder.LinkedBindingBuilder
import org.joda.time.Duration
import java.time.Duration as JavaDuration

private const val SECONDS_IN_1_DAY: Long = 60 * 60 * 24
private const val SECONDS_IN_14_DAYS: Long = 60 * 60 * 24 * 14

enum class JobPriority {
    // Ordering matters, as ordinals are used for comparison

    /**
     * These are critical jobs, and will result in serious user-visible or business impact if they are not processed.
     * Examples are jobs that processing orders, make customer payments, etc.
     * Page oncall for errors and processing delay > 4 hours.
     */
    CRITICAL,

    /**
     * These jobs may result in user-visible or business impact, but processing is not required for any critical user journey.
     * This is the default priority if none is specified explicitly.
     * Monitored via tickets to pods for errors.
     */
    NORMAL,

    /**
     * Partial / delayed processing is tolerable for these jobs.
     * Monitored via tickets to pods for errors.
     */
    LOW,

    /**
     * Infrequent processing or significant delays are tolerable for these jobs.
     * Not monitored.
     */
    EXTRA_LOW,
    ;

    companion object {
        val DEFAULT = NORMAL
    }
}

@Suppress("THIS_IS_ACTUALLY_A_LEGIT_USE_CASE_OF_TYPEALIAS")
internal typealias JobsPendingPublishPreprocessorBinding<J> =
    LinkedBindingBuilder<in JobsPendingPublishPreprocessor<in J>>.(binder: Binder) -> Unit

data class AmazonSqsQueueConfig<J : MqJob>(
    /**
     * Name of the queue. Must be unique in the service.
     * The actual queue name created in SQS will be prefixed with "serviceName_env_*",
     * e.g. "backend_production_queue".
     */
    val queueName: String,
    val jobClass: Class<out J>,
    val handlerClass: Class<out JobHandler<J>>,
    /**
     * Maximum number of attempts before a job is deadlettered. This is passed to SQS.
     * A value of at least 3 is recommended, as simple failures like network errors count towards this.
     */
    val maxAttempts: Int = 10,
    val consumerCount: ConsumerCount = ConsumerCount.PerWorker(1),
    val messageRetentionSeconds: Long = SECONDS_IN_14_DAYS,
    val maximumAgeOfOldestJobSeconds: Long = SECONDS_IN_1_DAY,
    val logSuccessfulPublish: Boolean = true,
    /**
     * Wait interval between the processing of two messages (in ms).
     * This value can be positive only if consumersPerWorker == 1.
     */
    val messageDelayMillis: Long = 0,
    val jobsPendingPublishPreprocessorBindings: List<JobsPendingPublishPreprocessorBinding<J>> = listOf(),

    /**
     * Queue priority
     */
    val priority: JobPriority = JobPriority.DEFAULT,
    val jobHandlerProvidesOwnTransactionalGuarantee: Boolean = false,
    /**
     * See [DiscardPolicy]
     */
    val discardPolicy: DiscardPolicy = DiscardPolicy.None,
    /**
     * Marks this queue as intentionally publish-only: jobs are published to SQS but no consumer
     * is wired. Set automatically by [Builder.buildPublishOnlyModule]; do not set true manually.
     *
     * Used by [AmazonSqsInitializer.startConsumers] to skip consumer startup for these queues.
     */
    val publishOnly: Boolean = false,
    /**
     * Upper bound on the messages a consumer asks SQS for in one receive call, between 1 and [MAX_MESSAGES_PER_RECEIVE].
     *
     * The consumer handles a received batch one message at a time and abandons what is left once the batch runs past
     * its time budget. An abandoned message has still used one of its [maxAttempts], and SQS dead-letters it without
     * running the handler's dead-letter hook when the attempts run out. A queue whose handlers are slow should set this
     * to 1 so a received message is always handled.
     */
    val maxMessagesPerReceive: Int = MAX_MESSAGES_PER_RECEIVE,
) {

    init {
        check(maxAttempts >= 3) { "Max attempts must be at least 3 for SQS queue: $queueName" }
        check(maxMessagesPerReceive in 1..MAX_MESSAGES_PER_RECEIVE) {
            "Max messages per receive must be between 1 and $MAX_MESSAGES_PER_RECEIVE for SQS queue: $queueName"
        }
        check(consumerCount.count > 0) { "Consumers must be at least 1 for SQS queue: $queueName" }
        check(messageRetentionSeconds in 60..SECONDS_IN_14_DAYS) {
            "Message retention must be between 60 seconds and 14 days for SQS queue: $queueName"
        }
        check(maximumAgeOfOldestJobSeconds in 60..SECONDS_IN_14_DAYS) {
            "Message age alert must be between 60 seconds and 14 days for SQS queue: $queueName"
        }
        check(queueName.length <= MAX_QUEUE_NAME_LENGTH || queueName in ALLOWED_LONG_LEGACY_QUEUE_NAMES) {
            "Queue name is too long (> $MAX_QUEUE_NAME_LENGTH): $queueName" +
                " (${queueName.take(MAX_QUEUE_NAME_LENGTH)}|${queueName.drop(MAX_QUEUE_NAME_LENGTH)})"
        }
        check(messageDelayMillis == 0L || messageDelayMillis > 0L && consumerCount.count == 1) {
            "Message delay has to be non-negative and can be positive only if consumersPerWorker == 1"
        }
        requireNotNull(handlerClass.getAnnotation(TagProductArea::class.java)) {
            "${handlerClass.name} is missing a `TagProductArea` annotation"
        }
    }

    /** Populated when the queue is created by the lifecycle listener. */
    var queueUrl: String? = null
    var deadLetterQueueUrl: String? = null

    companion object {
        /** The max number of messages SQS allows you to receive at once. */
        const val MAX_MESSAGES_PER_RECEIVE = 10

        // TODO(mgersh): rename these queues that snuck in and remove this exception
        private val ALLOWED_LONG_LEGACY_QUEUE_NAMES = setOf(
            "salesforce-create-attribution-brand-lead-referral-message",
            "send-issue-report-window-extension-request-to-zendesk",
        )

        /**
         * The SQS name length limit is 80, and we prefix the appname (limit 16) plus env name (limit 10)
         * plus "dlq" plus the underscores. That leaves us with 80-16-10-3-3 = 48
         */
        private const val MAX_QUEUE_NAME_LENGTH = 80 - 16 - 10 - 3 - 3

        inline fun <reified T : MqJob> builder(): Builder<T> {
            return Builder(T::class.java)
        }
    }

    class Builder<T : MqJob>(private val jobClass: Class<out T>) {
        private var queueName: String? = null
        private var handlerClass: Class<out JobHandler<T>>? = null
        private var maxAttempts: Int = 10
        private var consumerCount: ConsumerCount? = null
        private var messageRetentionPeriod: Duration? = null
        private var maximumAgeOfOldestJob: Duration? = null
        private var logSuccessfulPublish: Boolean = true
        private var messageDelayMillis: Long = 0
        private val jobsPendingPublishPreprocessorBindings = mutableListOf<JobsPendingPublishPreprocessorBinding<T>>()
        private var jobPriority = JobPriority.DEFAULT
        private var jobHandlerProvidesOwnTransactionalGuarantee = false
        private var discardPolicy: DiscardPolicy = DiscardPolicy.None
        private var maxMessagesPerReceive: Int = MAX_MESSAGES_PER_RECEIVE

        fun queueName(queueName: String): Builder<T> {
            require(queueName.isNotEmpty())
            this.queueName = queueName
            return this
        }

        fun handlerClass(handlerTypeLiteral: TypeLiteral<out JobHandler<T>>): Builder<out T> {
            @Suppress("UNCHECKED_CAST")
            this.handlerClass = handlerTypeLiteral.rawType as Class<out JobHandler<T>>
            return this
        }

        inline fun <reified J : JobHandler<T>> handlerClass(): Builder<out T> {
            return handlerClass(object : TypeLiteral<J>() {})
        }

        fun maxAttempts(maxAttempts: Int): Builder<T> {
            require(maxAttempts > 0)
            this.maxAttempts = maxAttempts
            return this
        }

        fun consumersPerWorker(consumersPerWorker: Int): Builder<T> {
            require(consumersPerWorker > 0)
            require(this.consumerCount == null) { "ConsumerCount already set!" }
            this.consumerCount = ConsumerCount.PerWorker(consumersPerWorker)
            return this
        }

        /**
         * Default number of consumer leases to make available. This will determine how many instances of this job can
         * execute in parallel.
         * Can be overridden by [JobSettings.CONSUMER_COUNT_FOR_QUEUE_OVERRIDE]
         */
        fun defaultConsumerCount(consumers: Int): Builder<T> {
            require(consumers > 0)
            require(this.consumerCount == null) { "ConsumerCount already set!" }
            this.consumerCount = ConsumerCount.PerServiceGroup(consumers)
            return this
        }

        /**
         * How long messages should be retained. Messages older than this time will be dead-lettered.
         *
         * If this is less than [maximumAgeOfOldestJob], this queue will never alert for age, so make sure a
         * monitor is set up for dead-lettering. The default is 14 days.
         */
        fun messageRetentionPeriod(messageRetentionPeriod: Duration): Builder<T> {
            this.messageRetentionPeriod = messageRetentionPeriod
            return this
        }

        fun messageRetentionPeriod(messageRetentionPeriod: JavaDuration): Builder<T> {
            return messageRetentionPeriod(messageRetentionPeriod.toJodaDuration())
        }

        /**
         * What the timed SLO for this queue should be.
         * The default is 1 Day. It must be at least 1 minute.
         *
         *  - As the queue approaches its [maximumAgeOfOldestJob], additional resources (up to a limit) will be
         *    assigned to it (autoscaling). This queue, in turn, will apply backpressure to other asynchronous
         *    publishers of this job.
         *  - Exceeding [maximumAgeOfOldestJob] will result in an alert triggering.
         *  - If [messageRetentionPeriod] is less than [maximumAgeOfOldestJob] no alert will trigger.
         *
         * **For more information see:**
         * [Job SLO Design Doc](https://docs.google.com/document/d/1-obXnnc25tBaIJ4uwUeMmgXw5kcHEAuMis56zB9kDdk)
         */
        fun maximumAgeOfOldestJob(maximumAgeOfOldestJob: Duration): Builder<T> {
            this.maximumAgeOfOldestJob = maximumAgeOfOldestJob
            return this
        }

        fun maximumAgeOfOldestJob(maximumAgeOfOldestJob: JavaDuration): Builder<T> {
            return maximumAgeOfOldestJob(maximumAgeOfOldestJob.toJodaDuration())
        }

        fun logSuccessfulPublish(logSuccessfulPublish: Boolean): Builder<T> {
            this.logSuccessfulPublish = logSuccessfulPublish
            return this
        }

        fun messageDelayMillis(messageDelayMillis: Long): Builder<T> {
            require(messageDelayMillis >= 0)
            this.messageDelayMillis = messageDelayMillis
            return this
        }

        /**
         * Adds a preprocessor that runs before publishing in transaction or using publishBatch. Multiple preprocessors can
         * be installed.
         */
        fun jobsPendingPublishPreprocessorBinding(
            bindingProvider: JobsPendingPublishPreprocessorBinding<T>,
        ): Builder<out T> {
            jobsPendingPublishPreprocessorBindings.add(bindingProvider)
            return this
        }

        /**
         * Adds a preprocessor that runs before publishing in transaction or using publishBatch. Multiple preprocessors can
         * be installed.
         *
         * @see [jobsPendingPublishPreprocessorBinding]
         */
        fun jobsPendingPublishPreprocessor(
            jobsPendingPublishPreprocessor: TypeLiteral<out JobsPendingPublishPreprocessor<in T>>,
        ): Builder<out T> = jobsPendingPublishPreprocessorBinding { to(jobsPendingPublishPreprocessor) }

        /**
         * Adds a preprocessor that runs before publishing in transaction or using publishBatch. Multiple preprocessors can
         * be installed.
         *
         * @see [jobsPendingPublishPreprocessorBinding]
         */
        inline fun <reified P : JobsPendingPublishPreprocessor<in T>> jobsPendingPublishPreprocessor(): Builder<out T> {
            return jobsPendingPublishPreprocessorBinding { to(typeLiteral<P>()) }
        }

        /**
         * Not presently used. May be used in the future.
         */
        fun jobPriority(jobPriority: JobPriority): Builder<out T> {
            this.jobPriority = jobPriority
            return this
        }

        /**
         * Set to true would skip job ticket creation when job is published within write transaction, so the handler need to
         * provide transactional guarantee to make sure if the transaction is reverted, the job can be handled properly.
         */
        fun jobHandlerProvidesOwnTransactionalGuarantee(): Builder<T> {
            jobHandlerProvidesOwnTransactionalGuarantee = true
            return this
        }

        /** See [AmazonSqsQueueConfig.maxMessagesPerReceive]. */
        fun maxMessagesPerReceive(maxMessagesPerReceive: Int): Builder<T> {
            require(maxMessagesPerReceive in 1..MAX_MESSAGES_PER_RECEIVE)
            this.maxMessagesPerReceive = maxMessagesPerReceive
            return this
        }

        fun discardJobsOlderThan(maxAge: Duration): Builder<T> {
            discardPolicy = DiscardPolicy.DiscardIfTooOld(maxAge)
            return this
        }

        fun discardJobsOlderThan(maxAge: JavaDuration): Builder<T> {
            return discardJobsOlderThan(maxAge.toJodaDuration())
        }

        private fun build(): AmazonSqsQueueConfig<T> {
            checkNotNull(handlerClass)
            check(!queueName.isNullOrEmpty())

            return AmazonSqsQueueConfig(
                queueName = queueName!!,
                jobClass = jobClass,
                handlerClass = handlerClass!!,
                maxAttempts = maxAttempts,
                consumerCount = consumerCount ?: ConsumerCount.PerWorker(1),
                messageRetentionSeconds = messageRetentionPeriod?.standardSeconds ?: SECONDS_IN_14_DAYS,
                maximumAgeOfOldestJobSeconds = maximumAgeOfOldestJob?.standardSeconds ?: SECONDS_IN_1_DAY,
                logSuccessfulPublish = logSuccessfulPublish,
                messageDelayMillis = messageDelayMillis,
                jobsPendingPublishPreprocessorBindings = jobsPendingPublishPreprocessorBindings,
                priority = jobPriority,
                jobHandlerProvidesOwnTransactionalGuarantee = jobHandlerProvidesOwnTransactionalGuarantee,
                discardPolicy = discardPolicy,
                maxMessagesPerReceive = maxMessagesPerReceive,
            )
        }

        fun buildModule(): AmazonSqsQueueInstallerModule {
            return AmazonSqsQueueInstallerModule(build())
        }

        fun buildPublishOnlyModule(): AmazonSqsQueuePublishOnlyInstallerModule {
            return AmazonSqsQueuePublishOnlyInstallerModule(build().copy(publishOnly = true))
        }
    }
}

/**
 * Number of parallel threads
 */
sealed interface ConsumerCount {
    val count: Int

    /**
     * Number of consumer threads per host, multiplied by LEASED_JOB_MULTIPLICITY if the Job leasing service is enabled.
     */
    data class PerWorker(override val count: Int) : ConsumerCount

    /**
     * Number of parallel threads across all hosts in the service group.
     * This includes `web` pods, but they shouldn't be running any queue consumers.
     */
    data class PerServiceGroup(override val count: Int) : ConsumerCount
}
