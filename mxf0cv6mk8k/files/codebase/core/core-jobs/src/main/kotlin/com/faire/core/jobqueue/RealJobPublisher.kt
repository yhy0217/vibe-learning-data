package com.faire.core.jobqueue

import com.faire.api.IncorrectWriteModeException
import com.faire.common.mapToSet
import com.faire.common.plusMillis
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.MessageQueuePublisher
import com.faire.core.jobqueue.amazonsqs.PendingMessage
import com.faire.core.jobqueue.amazonsqs.PublishResult
import com.faire.core.jobqueue.metrics.TicketedJobMetric
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.WriteModeAdjudicator
import com.faire.core.time.Clock
import com.faire.delayer.DelayerClient
import com.faire.delayer.ScheduleJobsRequest
import com.faire.metrics.MetricsClient
import com.faire.persistence.Transactor
import com.faire.settings.JobSettings
import com.faire.settings.Settings
import com.faire.writemode.WriteMode
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting
import org.joda.time.DateTime
import java.time.Duration
import java.time.Instant
import kotlin.concurrent.getOrSet

private val logger = Logger.getLogger(ProductArea.JOBS)

/**
 * Transaction-local buffer of jobs waiting to be published when the current transaction finishes.
 *
 * The first publish in a transaction installs the appropriate commit hook and subsequent publishes
 * append to the same buffer so the transaction publishes as a single unit.
 */
private val queuedJobsInSession: ThreadLocal<MutableList<JobWithDelay<MqJob>>> = ThreadLocal()

/** Approximately 30KiB worth of jobs in a 100-message batch. */
private const val MAX_JOB_COUNT_FOR_MESSAGE_SIZE = 100

/** Arbitrarily chosen number, this adjusts how many tickets are inserted in a single INSERT */
private const val BATCH_JOB_CREATION_SIZE = 512

/**
 * Production implementation of [JobPublisher].
 *
 * At a high level this class validates publish requests, batches jobs by transaction, and decides
 * how to hand them off to the job system:
 *
 * - outside a transaction, jobs are published immediately
 * - inside a read-only transaction, or when job tickets are disabled, jobs are buffered and
 *   published best-effort after commit
 * - inside a read-write transaction with job tickets enabled, jobs are published in a pre-commit
 *   hook so they run if and only if the transaction commits successfully
 *
 * After jobs are prepared they are split between direct queue publishing and the delayer service
 * based on the configured maximum native queue delay.
 *
 * This KDoc stays intentionally high level; the inline comments below document the lower-level
 * batching, delay padding, and ticketing details.
 */
@Singleton
internal class RealJobPublisher @Inject constructor(
    private val queueConfigs: Map<Class<out MqJob>, AmazonSqsQueueConfig<*>>,
    private val queuePreprocessorProvider: JobsPendingPublishPreprocessorProvider,
    private val clock: Clock,
    private val messageQueuePublisher: MessageQueuePublisher,
    private val jobTicketMaster: JobTicketMaster,
    private val settings: Settings,
    private val transactor: Transactor,
    private val delayerClient: DelayerClient,
    private val jobSerializer: JobSerializer,
    private val metricsClient: MetricsClient,
    private val writeModeAdjudicator: WriteModeAdjudicator,
    private val sessionDataProvider: SessionDataProvider,
) : JobPublisher {

    override val maxDelay: Duration
        get() = maxOf(
            Duration.ofSeconds(settings.get(JobSettings.MAX_DELAY_TO_SEND_TO_DELAYER_SECONDS)),
            messageQueuePublisher.maxSupportedDelay,
        )

    override fun <J : MqJob> publish(job: J) {
        publish(job, Duration.ZERO)
    }

    override fun <J : MqJob> publish(job: J, delay: Duration) {
        publishInternal(listOf(JobWithDelay(job, delay)))
    }

    override fun <J : MqJob> publishBatch(jobs: List<JobWithDelay<J>>) {
        publishInternal(jobs)
    }

    override fun <J : MqJob> publishInBatch(jobs: List<J>) {
        publishBatch(jobs.map { JobWithDelay(it, Duration.ZERO) })
    }

    override fun <J : MqJob> delayedPublish(job: J, publishAt: DateTime) {
        publish(job, Duration.between(clock.currentInstant(), Instant.ofEpochMilli(publishAt.millis)))
    }

    override fun <J : MqJob> delayedPublishInBatch(jobs: List<JobWithPublishAt<J>>) {
        publishBatch(
            jobs.map { jobWithPublishAt ->
                val delay = Duration.between(clock.currentInstant(), Instant.ofEpochMilli(jobWithPublishAt.publishAt.millis))
                JobWithDelay(jobWithPublishAt.job, delay)
            },
        )
    }

    /**
     * Validates publishability, then routes the jobs into the correct publication path for the
     * current transaction mode.
     */
    private fun <J : MqJob> publishInternal(jobs: List<JobWithDelay<J>>) {
        if (jobs.isEmpty()) {
            return
        }

        // Don't publish jobs for regular users as they can have side-effects when in read-only write mode,
        // but fail loudly for employees so they are aware that the job wasn't published.
        if (writeModeAdjudicator.get() == WriteMode.WRITE_MODE_RO) {
            logger.warn(
                message = "Jobs not published in read-only write mode",
                metadata = mapOf("jobClass" to (jobs.first().job::class.simpleName ?: "")),
            )

            val sessionData = sessionDataProvider.get()

            if (sessionData == null || !sessionData.isEmployee) {
                return
            }

            throw IncorrectWriteModeException(
                "Cannot publish jobs in read-only mode. " +
                    "Request INTERNAL_EDIT_MODE (App-FaireAdmin-<Env>-EditMode) access via Opal to enable write operations.",
            )
        }

        for (jobWithDelay in jobs) {
            val config = queueConfigs.getValue(jobWithDelay.job.javaClass)
            checkNotNull(config.queueUrl) {
                "Queue ${config.queueName} not initialized, the lifecycle listener must run before publishing"
            }
            require(jobWithDelay.delay <= maxDelay) {
                "${jobWithDelay.job.javaClass.name} delay of ${jobWithDelay.delay} exceeds $maxDelay"
            }
        }

        if (!transactor.inTransaction()) {
            @Suppress("UNCHECKED_CAST")
            publishSetOfJobs(jobs as List<JobWithDelay<MqJob>>, false)
            return
        }

        // Initialize the thread local to store jobs for the duration of the transaction.
        // They will get published at the end.
        val queuedJobs = queuedJobsInSession.getOrSet { mutableListOf() }

        if (transactor.inReadOnlyTransaction() || !jobTicketMaster.jobTicketsEnabled()) {
            // In a read transaction, we simply queue up until the end and publish in the post-commit hook.
            // Since the transaction has no side effects anyway, this is best-effort.
            // The purpose is simply to batch the jobs and reduce how many network calls are made.

            // In a RW transaction when job tickets are not installed, this is still best-effort,
            // but prevents the job running before the transaction has committed its changes.

            val session = transactor.joinReadOnly()!!
            if (queuedJobs.isEmpty()) {
                session.addPostCommitTask(PublishTask(ticketed = false))
                session.addPostRollbackTask { queuedJobsInSession.remove() }
            }
        } else {
            // In a read-write transaction, we make use of job tickets to guarantee that published jobs run if and only if
            // the transaction commits. The publishes are done in a pre-commit hook so that the transaction can be aborted if
            // job publishing fails.
            val session = transactor.joinReadWrite()!!

            if (queuedJobs.isEmpty()) {
                /**
                 * Add a last task before transaction completes only when enqueueing the first job for this transaction.
                 *
                 * To ensure that jobs are published after all processing that may attempt to publish jobs, we perform the
                 * job publishing as the last task before the transaction completes
                 */
                session.addLastTaskBeforeTransactionCompletes(PublishTask(ticketed = true))
                session.addPostRollbackTask { queuedJobsInSession.remove() }
                session.addPostCommitTask {
                    if (queuedJobsInSession.get() != null) {
                        logger.error(
                            Exception(),
                            "Bug in ticketed job publishing: new jobs added since before transaction complete task ran! " +
                                "Jobs: ${queuedJobsInSession.get().map { it.job.description() }}",
                        )
                        PublishTask(ticketed = false).run()
                    }
                }
                metricsClient.incrementCounter(METRIC_TRANSACTION_WITH_TICKETED_JOB)
            }
        }

        @Suppress("UNCHECKED_CAST")
        queuedJobs.addAll(jobs as List<JobWithDelay<MqJob>>)
    }

    /**
     * Converts preprocessed jobs into transport-ready messages, adding job-ticket metadata only for
     * the jobs that require transactional guarantees in the current publish mode.
     */
    private fun pendingJobToMessageBatched(
        pendingJobs: List<JobWithDelay<MqJob>>,
        ticketed: Boolean,
    ): List<PendingMessage<MqJob>> {
        // Partition the jobs into those that use tickets and those that do not
        val (jobsUsingTickets, jobsWithoutTickets) = pendingJobs.partition { shouldUseTicket(it, ticketed) }

        val pendingMessagesWithJobTickets = createJobsWithTickets(jobsUsingTickets)

        val pendingMessagesWithoutJobTickets = jobsWithoutTickets.map { pendingJob ->
            jobSerializer.prepareMessage(pendingJob.job, pendingJob.delay, mapOf())
        }

        return pendingMessagesWithJobTickets + pendingMessagesWithoutJobTickets
    }

    /**
     * Creates job tickets for the subset of jobs that should only run after the current transaction
     * commits, then serializes those tickets into message metadata.
     */
    private fun createJobsWithTickets(jobs: List<JobWithDelay<MqJob>>): List<PendingMessage<MqJob>> {
        if (jobs.isEmpty()) return listOf()

        // a map of job reference to job's run-at time, job reference is a unique identifier for each job
        // in the current batch, here we use their index
        val jobsRunAt = jobs.map { clock.currentDateTime().plusMillis(it.delay.toMillis()) }

        val jobTickets = jobsRunAt.asSequence()
            .chunked(BATCH_JOB_CREATION_SIZE) { chunk ->
                jobTicketMaster.createBatch(session = transactor.joinReadWrite()!!, jobsRunAt = chunk)
            }
            .flatten()
            .toList()

        for (pendingJob in jobs) {
            publishTicketedJobMetrics(pendingJob)
        }
        val jobToExtraMetadataMap = jobTickets.map { it.getMetadata() }

        return jobs.zip(jobToExtraMetadataMap) { pendingJob, extraMetadata ->
            jobSerializer.prepareMessage(pendingJob.job, pendingJob.delay, extraMetadata)
        }
    }

    private fun publishTicketedJobMetrics(pendingJob: JobWithDelay<MqJob>) {
        TicketedJobMetric.increment(
            TicketedJobMetric.Labels.QUEUE_NAME withValue queueConfigs.getValue(pendingJob.job.javaClass).queueName,
        )
    }

    /** Returns true when this job should carry a transactional job ticket in the current publish path. */
    private fun shouldUseTicket(
        pendingJob: JobWithDelay<MqJob>,
        ticketed: Boolean,
    ): Boolean {
        if (!ticketed) return false
        return !queueConfigs.getValue(pendingJob.job.javaClass).jobHandlerProvidesOwnTransactionalGuarantee
    }

    /**
     * Preprocesses buffered jobs, serializes them into pending messages, and routes each message to
     * either direct queue publishing or the delayer service.
     */
    private fun publishSetOfJobs(jobs: List<JobWithDelay<MqJob>>, ticketed: Boolean) {
        val pendingJobs = jobs.groupBy { queueConfigs.getValue(it.job.javaClass) }
            .flatMap { (queue, jobs) ->
                val preprocessor = queuePreprocessorProvider.get(queue.jobClass)
                preprocessor.prepublish(jobs)
            }

        if (pendingJobs.isEmpty()) return

        val processedJobs = pendingJobToMessageBatched(pendingJobs, ticketed)

        // Jobs with small delays go to the message system directly, the rest go to the delayer service to be scheduled.
        val (directJobs, delayedJobs) = processedJobs.partition { it.delay <= messageQueuePublisher.maxSupportedDelay }

        publishDirectJobs(directJobs)
        sendDelayedJobs(delayedJobs)
    }

    /**
     * Publishes jobs directly to the queueing system.
     *
     * When called from inside a transaction we pad the delay slightly so pre-commit publishing is
     * less likely to race with the transaction commit and perform wasteful early work.
     */
    private fun publishDirectJobs(jobs: List<PendingMessage<MqJob>>) {
        val totalBatchCount = messageQueuePublisher.countNumberOfRequestsToSend(jobs).toLong()
        if (totalBatchCount > 10) {
            logger.info(
                "Enqueuing a lot of job batches in one transaction ($totalBatchCount) can this transaction be split up?",
            )
        }

        // When publishing in pre-commit, add some delay so the jobs don't try to run before the commit happens.
        // There is no issue if the jobs do run before we commit, but it is wasteful processing.
        // In post-commit, there is no need since the transaction has committed already.
        val minimumDelay = if (transactor.inTransaction()) {
            // Add extra delay, to reduce the probability of jobs running before the transaction commits.
            // This is a rough heuristic based on how many requests need to be made to the job subsystem.
            Duration.ofSeconds(
                (totalBatchCount / ESTIMATED_BATCHES_PER_SECOND + 1)
                    .coerceAtMost(MAX_EXTRA_DELAY_SECONDS),
            )
        } else {
            // SQS delay must be zero or greater.
            Duration.ZERO
        }

        val paddedJobs = jobs.map {
            it.copy(delay = it.delay.coerceAtLeast(minimumDelay))
        }

        val result = messageQueuePublisher.publishMessages(paddedJobs)
        logPublishingResult(result)
        if (result.failures.isNotEmpty()) {
            val codes = result.failures.mapToSet { it.failureCode }
            throw JobPublishingFailedException("Job publishing failed, failureCodes: $codes", result.throwable)
        }
    }

    /** Sends jobs whose delay exceeds direct queue support to the delayer service instead. */
    private fun sendDelayedJobs(jobs: List<PendingMessage<MqJob>>) {
        val delayedJobs = jobs.map { pendingMessage ->
            val queueConfig = queueConfigs.getValue(pendingMessage.sideData.javaClass)
            ScheduleJobsRequest.DelayedJob(
                delaySeconds = pendingMessage.delay.toSeconds(),
                queueUrl = queueConfig.queueUrl,
                jobJson = pendingMessage.body,
                metadata = pendingMessage.metadata,
            )
        }
        try {
            if (delayedJobs.isNotEmpty()) {
                delayerClient.ScheduleJobs().executeBlocking(
                    ScheduleJobsRequest(delayedJobs),
                )
                logDelayerPublishingResult(jobs)
            }
        } catch (e: Exception) {
            logger.error(e, "Publishing delayed jobs failed")
            throw e
        }
    }

    private fun logPublishingResult(result: PublishResult<MqJob>) {
        result.successes.groupBy { it.pendingMessage.queueId }
            .forEach { (_, successes) ->
                val config = queueConfigs.getValue(successes.first().pendingMessage.sideData::class.java)
                if (config.logSuccessfulPublish) {
                    // Truncate to at most 100 jobs in the message, ~30KB.
                    val jobInfos = successes
                        .subList(0, successes.size.coerceAtMost(MAX_JOB_COUNT_FOR_MESSAGE_SIZE))
                        .joinToString { success ->
                            val job = success.pendingMessage
                            "[messageId=${success.generatedId}][job=${job.sideData.description()}][delay=${job.delay}]" +
                                "[ticket=${job.metadata[JOB_TICKET_ATTRIBUTE_NAME]}]"
                        }
                    val truncated = if (successes.size > MAX_JOB_COUNT_FOR_MESSAGE_SIZE) "... (truncated)" else ""
                    logger.info("Published ${successes.size} jobs: $jobInfos$truncated")
                }
            }

        if (result.throwable != null || result.failures.isNotEmpty()) {
            logger.warn(result.throwable) {
                "Failed to publish batch job: " + result.failures.joinToString { failure ->
                    val msg = failure.pendingMessage
                    "[body=${msg.sideData.description()}][delay=${msg.delay}]" +
                        "[code=${failure.failureCode}][reason=${failure.failureMessage}]"
                }
            }
        }
    }

    private fun logDelayerPublishingResult(jobs: List<PendingMessage<MqJob>>) {
        jobs.groupBy { it.queueId }
            .forEach { (_, successes) ->
                val config = queueConfigs.getValue(successes.first().sideData::class.java)
                if (config.logSuccessfulPublish) {
                    // Truncate to at most 100 jobs in the message, ~30KB.
                    val jobInfos = successes.subList(0, successes.size.coerceAtMost(100))
                        .joinToString { job ->
                            "[job=${job.sideData.description()}][delay=${job.delay}]" +
                                "[ticket=${job.metadata[JOB_TICKET_ATTRIBUTE_NAME]}]"
                        }
                    val truncated = if (successes.size > 100) "... (truncated)" else ""
                    logger.info("Published ${successes.size} jobs to delayer: $jobInfos$truncated")
                }
            }
    }

    /**
     * Flushes the transaction-local job buffer using the mode chosen when the hook was installed,
     * then clears the thread-local so later transactions start cleanly.
     */
    private inner class PublishTask(private val ticketed: Boolean) : Runnable {
        override fun run() {
            val queuedJobs = queuedJobsInSession.get()
            queuedJobsInSession.remove()

            publishSetOfJobs(queuedJobs, ticketed)
        }
    }

    companion object {
        internal const val JOB_TICKET_ATTRIBUTE_NAME = "TICKET"
        internal const val JOB_TICKET_SHARD_ATTRIBUTE_NAME = "TICKET_SHARD_ID"
        internal const val JOB_TICKET_RUNAT_ATTRIBUTE_NAME = "TICKET_RUN_AT"
        internal const val JOB_TICKET_DATABASE_TYPE_ATTRIBUTE_NAME = "TICKET_DATABASE_TYPE"

        private const val MAX_EXTRA_DELAY_SECONDS = 10L

        internal const val METRIC_TRANSACTION_WITH_TICKETED_JOB = "transaction_with_ticketed_job"

        // Assuming about 50ms per call.
        @VisibleForTesting
        internal const val ESTIMATED_BATCHES_PER_SECOND = 20
    }
}
