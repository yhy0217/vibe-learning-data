package com.faire.core.jobqueue.amazonsqs

import com.faire.cluster.leasing.NoopLeaseModule
import com.faire.core.executors.FakeScheduledExecutorService
import com.faire.core.jobqueue.ForSqsConsumerDispatch
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.NoopTicketedJobsModule
import com.faire.core.jobqueue.TestSessionDataProviderForJobsModule
import com.faire.core.jobqueue.amazonsqs.ImmediateConsumeJobPublisher.Companion.DELAY_SECONDS
import com.faire.core.jobqueue.amazonsqs.TestJob.Companion.TEST_JOB_SINGLETON_CONFIG
import com.faire.core.jobqueue.amazonsqs.metrics.ImmediateConsumeJobDurationMetric
import com.faire.core.jobqueue.amazonsqs.metrics.ImmediateConsumeJobExecutionDelayMetric
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.TestClock
import com.faire.persistence.FairePersistenceTestRule
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.ScheduledExecutorService

@TagProductArea(ProductArea.JOBS)
@DisableInjectorCache
internal class ImmediateConsumeJobPublisherTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            AmazonSqsTestModule(
                jobPublisherClass = ImmediateConsumeJobPublisher::class.java,
                useDirectExecutor = false,
                testJobConfigs = listOf(TEST_JOB_SINGLETON_CONFIG),
            ),
            NoopTicketedJobsModule,
            TestSessionDataProviderForJobsModule,
            NoopLeaseModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<ScheduledExecutorService>().annotatedWith<ForSqsConsumers>().to<FakeScheduledExecutorService>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var jobPublisher: JobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    @ForSqsConsumerDispatch
    private lateinit var scheduledExecutorService: FakeScheduledExecutorService

    @Inject
    private lateinit var jobHandlerSingleton: TestJobHandlerSingleton

    @Test
    fun `successful handle`() {
        val offset = 1L
        jobPublisher.publish(TestJob())
        clock.advance(DELAY_SECONDS * 1000 - offset)
        scheduledExecutorService.tick()
        assertThat(jobHandlerSingleton.handles).isEqualTo(0)
        clock.advance(offset)
        scheduledExecutorService.tick()
        assertThat(jobHandlerSingleton.handles).isEqualTo(1)
        assertThat(jobHandlerSingleton.lastJobStatus).isEqualTo(JobRun.done())
        assertThatMetric(ImmediateConsumeJobExecutionDelayMetric)
            .withLabels(
                ImmediateConsumeJobExecutionDelayMetric.Labels.JOB_PRIORITY withValue TEST_JOB_SINGLETON_CONFIG.priority,
                ImmediateConsumeJobExecutionDelayMetric.Labels.JOB_NAME withValue TestJobHandlerSingleton::class,
            )
            .hasSumValueOf(0)
        assertThatMetric(ImmediateConsumeJobDurationMetric)
            .withLabels(
                ImmediateConsumeJobDurationMetric.Labels.JOB_NAME withValue TestJobHandlerSingleton::class,
            ).recordedAtLeastOneMetric()
    }

    @Test
    fun `failed handle`() {
        val error = Exception("testtest")
        jobPublisher.publish(TestJob(status = JobRun.retry(cause = error)))
        scheduledExecutorService.tick()
        assertThat(jobHandlerSingleton.handles).isEqualTo(0)
        clock.advance(DELAY_SECONDS * 1000)
        scheduledExecutorService.tick()
        assertThat(jobHandlerSingleton.handles).isEqualTo(1)
        assertThat(jobHandlerSingleton.lastJobStatus).isEqualTo(JobRun.retry(cause = error))
        assertThatMetric(ImmediateConsumeJobExecutionDelayMetric)
            .withLabels(
                ImmediateConsumeJobExecutionDelayMetric.Labels.JOB_PRIORITY withValue TEST_JOB_SINGLETON_CONFIG.priority,
                ImmediateConsumeJobExecutionDelayMetric.Labels.JOB_NAME withValue TestJobHandlerSingleton::class,
            )
            .hasSumValueOf(0)
        assertThatMetric(ImmediateConsumeJobDurationMetric)
            .withLabels(
                ImmediateConsumeJobDurationMetric.Labels.JOB_NAME withValue TestJobHandlerSingleton::class,
            ).recordedAtLeastOneMetric()
    }

    @Test
    fun `handles abort exception`() {
        val message = "ABORTING VIA EXCEPTION"
        jobHandlerSingleton.handleBodies.add {
            throw JobHandler.AbortJobException(message)
        }
        jobPublisher.publish(TestJob())
        clock.advance(DELAY_SECONDS * 1000)
        scheduledExecutorService.tick()
        assertThat(jobHandlerSingleton.handles).isEqualTo(1)
        // because we threw, the status will not be recorded
        assertThat(jobHandlerSingleton.lastJobStatus).isNull()
    }

    @Test
    fun `handles skip exception`() {
        val message = "SKIPPING VIA EXCEPTION"
        jobHandlerSingleton.handleBodies.add {
            throw JobHandler.SkipJobException(message)
        }
        jobPublisher.publish(TestJob())
        clock.advance(DELAY_SECONDS * 1000)
        scheduledExecutorService.tick()
        assertThat(jobHandlerSingleton.handles).isEqualTo(1)
        // because we threw, the status will not be recorded
        assertThat(jobHandlerSingleton.lastJobStatus).isNull()
    }

    @Test
    fun `other exceptions should log error`() {
        val message = "RETRYING VIA EXCEPTION"
        jobHandlerSingleton.handleBodies.add {
            throw Exception(message)
        }
        jobPublisher.publish(TestJob())
        clock.advance(DELAY_SECONDS * 1000)
        scheduledExecutorService.tick()
        assertThat(jobHandlerSingleton.handles).isEqualTo(1)
        // because we threw, the status will not be recorded
        assertThat(jobHandlerSingleton.lastJobStatus).isNull()

        // for exceptions, we expect an error to be logged by the ImmediateConsumeJobPublisher
        val loggedError = TestErrorAppender.takeLastMessageContaining("Unexpected exception handling job")
        assertThat(loggedError).isNotNull()
    }
}
