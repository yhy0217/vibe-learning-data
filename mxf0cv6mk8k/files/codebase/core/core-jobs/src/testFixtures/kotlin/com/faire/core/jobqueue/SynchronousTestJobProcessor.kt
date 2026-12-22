package com.faire.core.jobqueue

import com.faire.core.inject.ActionScoper
import com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumer
import com.faire.core.tracing.trace
import com.faire.test.TestJob
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.reflect.full.hasAnnotation

/** Bounds the immediate-retry loop in [processJob] so a job that never becomes ready can't hang a test. */
private const val MAX_IMMEDIATE_RETRY_ATTEMPTS = 3

/**
 * Synchronously processes jobs for tests.
 */
@Singleton
internal class SynchronousTestJobProcessor @Inject constructor(
    private val tracer: Tracer,
    private val actionScoper: ActionScoper,
    private val jobHandlerScopedRunner: JobHandlerScopedRunner,
    private val jobRunResultsTracker: JobRunResultsTracker,
) : TestJobProcessor {

    override fun <T : MqJob> processJob(job: T, handlerProvider: JobHandlerProvider<T>) {
        tracer.trace(operation = AmazonSqsConsumer.OPT_JOB_RUN, resource = handlerProvider.jobHandlerName) {
            val testJob = TestJob(handlerProvider, job)
            val jobHandler = handlerProvider.get()

            var run = runOnce(job, jobHandler, testJob)
            var attempts = 1
            while (shouldImmediatelyRetry(job, run) && attempts < MAX_IMMEDIATE_RETRY_ATTEMPTS) {
                run = runOnce(job, jobHandler, testJob)
                attempts++
            }

            jobRunResultsTracker.maybeTrackResult(job, run)
        }
    }

    private fun <T : MqJob> runOnce(job: T, jobHandler: JobHandler<T>, testJob: TestJob<T>): JobRun {
        return actionScoper.executeOutsideScope {
            jobHandlerScopedRunner.runWithContextSeed(job, jobHandler) {
                testJob.run(jobHandler)
            }
        }
    }

    /**
     * Production redelivers a zero-delay [JobRun.tryLater] almost immediately via the real queue, but
     * the test harness has no queue to do that automatically, so such a result is otherwise dropped
     * after a single attempt. That's invisible for most jobs, but [AlwaysRunInTests] jobs (e.g.
     * [com.faire.core.event.EntityChangedEventJob]) exist specifically so service-to-service
     * replication reliably happens in tests without explicit developer action - silently dropping one
     * because a replica read raced a just-committed write breaks that contract. Retry those inline so
     * the job's own outcome (not a missing downstream read) determines whether it ultimately succeeds.
     */
    private fun <T : MqJob> shouldImmediatelyRetry(job: T, run: JobRun): Boolean {
        return run.state == RunState.NOT_READY &&
            run.minRetryDelaySeconds == 0 &&
            job::class.hasAnnotation<AlwaysRunInTests>()
    }
}
