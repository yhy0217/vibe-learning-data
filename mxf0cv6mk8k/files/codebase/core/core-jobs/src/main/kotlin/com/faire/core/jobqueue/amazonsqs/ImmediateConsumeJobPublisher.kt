package com.faire.core.jobqueue.amazonsqs

import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey
import com.faire.core.jobqueue.AllJobHandlers
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobHandlerScopedRunner
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.jobqueue.JobWithPublishAt
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.amazonsqs.metrics.ImmediateConsumeJobDurationMetric
import com.faire.core.jobqueue.amazonsqs.metrics.ImmediateConsumeJobExecutionDelayMetric
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.google.common.base.Stopwatch
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import org.joda.time.Period
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

private val logger = Logger.getLogger(ProductArea.JOBS)

/**
 * Job publisher that puts published jobs onto an executor for immediate consumption.
 * Use in development only to reduce overhead.
 */
@Singleton
internal class ImmediateConsumeJobPublisher @Inject constructor(
    @ForSqsConsumers private val executorService: ScheduledExecutorService,
    @ForSqsConsumers private val allJobHandlersProvider: Provider<AllJobHandlers>,
    private val jobConfigs: MutableMap<Class<out MqJob>, AmazonSqsQueueConfig<*>>,
    private val transactor: Transactor,
    private val jobHandlerScopedRunner: JobHandlerScopedRunner,
    private val clock: Clock,
    private val configVars: ConfigVars,
) : JobPublisher {
    override fun <J : MqJob> publish(job: J) {
        publish(job, Duration.ZERO)
    }

    override fun <J : MqJob> publish(job: J, delay: Duration) {
        val transaction = transactor.joinReadOnly()
        if (transaction != null) {
            transaction.addPostCommitTask { processJob(job, delay) }
            return
        }
        processJob(job, delay)
    }

    override fun <J : MqJob> publishBatch(jobs: List<JobWithDelay<J>>) {
        for (job in jobs) {
            publish(job.job, job.delay)
        }
    }

    override fun <J : MqJob> publishInBatch(jobs: List<J>) {
        for (job in jobs) {
            publish(job)
        }
    }

    override fun <J : MqJob> delayedPublish(job: J, publishAt: DateTime) {
        publish(job, Duration.between(clock.currentInstant(), Instant.ofEpochMilli(publishAt.millis)))
    }

    override fun <J : MqJob> delayedPublishInBatch(jobs: List<JobWithPublishAt<J>>) {
        for (job in jobs) {
            delayedPublish(job.job, job.publishAt)
        }
    }

    private fun <J : MqJob> processJob(job: J, delay: Duration) {
        val config = jobConfigs[job::class.java]

        val jobHandlerProvider = allJobHandlersProvider.get()[config!!.queueName]
        val jobDelay = delay.toSeconds().coerceAtLeast(DELAY_SECONDS)
        val expectedExecutionTime = clock.currentDateTime().plusSeconds(jobDelay.toInt())

        val logJobScheduling = configVars.getBoolean(CoreConfigKey.LOG_IN_MEMORY_JOB_SCHEDULING)
        if (logJobScheduling) {
            logger.info("Scheduling job to run. (Expected time=$expectedExecutionTime, job=$job)")
        }

        executorService.schedule(
            {
                val jobHandler = jobHandlerProvider.get()

                jobHandlerScopedRunner.runWithContextSeed(job, jobHandler) {
                    val executionDelay = Period(expectedExecutionTime, clock.currentDateTime()).toStandardSeconds().seconds
                    ImmediateConsumeJobExecutionDelayMetric.record(
                        executionDelay.toLong(),
                        ImmediateConsumeJobExecutionDelayMetric.Labels.JOB_PRIORITY withValue config.priority,
                        ImmediateConsumeJobExecutionDelayMetric.Labels.JOB_NAME withValue jobHandler::class,
                    )
                    val stopwatch = Stopwatch.createStarted()
                    try {
                        if (logJobScheduling) {
                            logger.info("Executing job now (delay=$executionDelay seconds, job=$job)")
                        }
                        jobHandler.handle(job)
                    } catch (e: JobHandler.AbortJobException) {
                        JobRun.abort(e.message, e.cause)
                    } catch (e: JobHandler.SkipJobException) {
                        JobRun.skip(e.message)
                    } catch (e: Exception) {
                        logger.error(e, "Unexpected exception handling job $job")
                    } finally {
                        ImmediateConsumeJobDurationMetric.record(
                            stopwatch.elapsed(TimeUnit.MILLISECONDS),
                            ImmediateConsumeJobDurationMetric.Labels.JOB_NAME withValue jobHandler::class,
                        )
                    }
                }
            },
            jobDelay,
            TimeUnit.SECONDS,
        )
    }

    override val maxDelay: Duration = Duration.ofDays(365)

    companion object {
        const val DELAY_SECONDS = 1L
    }
}
