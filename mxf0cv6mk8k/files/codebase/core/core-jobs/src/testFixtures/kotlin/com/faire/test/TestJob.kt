package com.faire.test

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobHandler.DeadLetterMetricTags
import com.faire.core.jobqueue.JobHandlerProvider
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import kotlin.reflect.full.findAnnotation

private val logger = Logger.getLogger(ProductArea.JOBS)

internal data class TestJob<T : MqJob>(
    internal val jobHandlerProvider: JobHandlerProvider<T>,
    internal val job: T,
) {
    fun run(jobHandler: JobHandler<T>): JobRun {
        val run = try {
            jobHandler.handle(job)
        } catch (e: JobHandler.AbortJobException) {
            JobRun.abort(e.message, e.cause)
        } catch (e: JobHandler.SkipJobException) {
            JobRun.skip(e.message)
        } catch (e: Throwable) {
            JobRun.retry(e)
        }
        if (run.failed && run.retry) {
            // We don't retry jobs in test, so maxAttempts = 1. If max attempts is reached, we send to dead letter queue.
            val jobHandlerProductArea = jobHandler::class.findAnnotation<TagProductArea>()!!.area
            val deadLetterMetricTags = DeadLetterMetricTags(
                productArea = jobHandlerProductArea,
                jobPriority = JobPriority.NORMAL,
            )
            jobHandler.onDeadLettered(job, run, deadLetterMetricTags)
        }

        // Logging with the same message format we do in real life (AmazonSqsConsumer).
        if (run.failed || run.message != null) {
            logger.log(
                if (run.failed) LogLevel.ERROR else LogLevel.INFO,
                run.cause,
                "job finished job.name=${jobHandlerProvider.jobHandlerSimpleName} job.state=${run.state}" +
                    if (run.message != null) " job.message=${run.message}" else "",
            )
        }
        return run
    }

    override fun toString(): String = job.description()
}
