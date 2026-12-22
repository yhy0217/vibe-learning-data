package com.faire.core.jobqueue.amazonsqs

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import kotlin.reflect.full.findAnnotation

open class TestJob(
    val status: JobRun = JobRun.done(),
    val x: Int = 0,
    val s: String = "",
    val someInnerThing: Inner? = null,
    val camelCase: String = "",
    val sleep: Long = 0,
    val entityId: Id<DbEntity>? = null,
    val sendAt: DateTime? = null,
    val overrideProductArea: ProductArea? = null,
) : MqJob {
    data class Inner(val id: Int)

    companion object {
        val TEST_JOB_CONFIG = AmazonSqsQueueConfig(
            queueName = "test",
            jobClass = TestJob::class.java,
            handlerClass = TestJobHandler::class.java,
            messageDelayMillis = 1L,
            maximumAgeOfOldestJobSeconds = 100,
        )

        val TEST_JOB_SINGLETON_CONFIG = AmazonSqsQueueConfig(
            queueName = "test",
            jobClass = TestJob::class.java,
            handlerClass = TestJobHandlerSingleton::class.java,
            messageDelayMillis = 1L,
            priority = JobPriority.CRITICAL,
        )
    }
}

@TagProductArea(ProductArea.JOBS)
@Suppress("ApplicationComponentsMustHaveSingletonAnnotation")
class TestJobHandler @Inject internal constructor(
    private val clock: TestClock,
) : JobHandler<TestJob> {
    var handles = 0

    /**
     * Add code to execute during job handler, allowing tests to customize what happens.
     * One handler is dequeued per job.
     */
    val handleBodies = mutableListOf<() -> Unit>()

    override fun handle(job: TestJob): JobRun {
        handles++
        handleBodies.removeFirstOrNull()?.invoke()
        clock.advance(job.sleep)
        return job.status
    }

    override fun onDeadLettered(
        job: TestJob,
        jobRun: JobRun,
        defaultMetricTags: JobHandler.DeadLetterMetricTags,
    ): JobHandler.DeadLetterMetricTags {
        return defaultMetricTags.copy(
            productArea = job.overrideProductArea ?: this::class.findAnnotation<TagProductArea>()!!.area,
            identifier = job.status.message ?: "No message provided",
        )
    }
}

// Simpler version of TestJobHandler
@TagProductArea(ProductArea.JOBS)
@Singleton
open class TestJobHandlerSingleton @Inject internal constructor(
    private val clock: TestClock,
) : JobHandler<TestJob> {
    var handles = 0
    var lastJobStatus: JobRun? = null

    /**
     * Add code to execute during job handler, allowing tests to customize what happens.
     * One handler is dequeued per job.
     */
    val handleBodies = mutableListOf<() -> Unit>()

    override fun handle(job: TestJob): JobRun {
        lastJobStatus = null
        handles++
        handleBodies.removeFirstOrNull()?.invoke()
        clock.advance(job.sleep)
        lastJobStatus = job.status
        return job.status
    }
}
