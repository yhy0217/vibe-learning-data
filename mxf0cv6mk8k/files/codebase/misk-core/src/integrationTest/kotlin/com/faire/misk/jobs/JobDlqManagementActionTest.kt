package com.faire.misk.jobs

import com.faire.api.isBadRequest
import com.faire.api.isNotFound
import com.faire.core.env.FakeEnvModule
import com.faire.core.executors.FaireExecutors
import com.faire.core.executors.FaireExecutorsModule
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.NoopTicketedJobsModule
import com.faire.core.jobqueue.TestSessionDataProviderForJobsModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsQueueConfig
import com.faire.core.jobqueue.amazonsqs.AmazonSqsTestModule
import com.faire.core.jobqueue.amazonsqs.TestJob.Companion.TEST_JOB_CONFIG
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClockModule
import com.faire.metrics.NoOpMetricsModule
import com.faire.misk.core.DeleteJobsRequest
import com.faire.misk.core.ListDlqsRequest
import com.faire.misk.core.ReenqueueJobsRequest
import com.faire.misk.core.ScanForJobsRequest
import com.faire.misk.core.ScanForJobsResponse
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.settings.DefaultSettingsModule
import com.faire.tracer.NoopTracerModule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

/**
 * These are simple API interface. For more detailed on the management logic, please see [AmazonSqsDlxJobManagerTest]
 */
@MiskTest
@TagProductArea(ProductArea.EVENTS)
internal class JobDlqManagementActionTest {

    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            val testJobConfig = TEST_JOB_CONFIG.copy().apply {
                queueUrl = "test"
                deadLetterQueueUrl = "test_dlq"
            }
            val testManagementJobConfig = AmazonSqsQueueConfig(
                queueName = "test-management",
                jobClass = TestManagementJob::class.java,
                handlerClass = TestManagementJobHandler::class.java,
                messageDelayMillis = 1L,
            ).apply {
                queueUrl = "test-management"
                deadLetterQueueUrl = "test-management_dlq"
            }
            install(AmazonSqsTestModule(testJobConfigs = listOf(testJobConfig, testManagementJobConfig)))
            install(FakeEnvModule)
            install(FaireExecutorsModule())
            install(NoopTicketedJobsModule)
            install(NoOpMetricsModule)
            bind<Transactor>().toInstance(FakeTransactor)
            install(NoopTracerModule)
            install(TestClockModule())
            install(DefaultSettingsModule())
            install(TestWriteModeAdjudicatorModule)
            install(TestSessionDataProviderForJobsModule)
        }
    }

    @Inject
    private lateinit var jobDlqManagementAction: JobDlqManagementAction

    @Inject
    private lateinit var faireExecutors: FaireExecutors

    @AfterEach
    fun after() {
        faireExecutors.close()
    }

    @Test
    fun `scanning queue that doesn't exist will lead to a 404`() {
        assertThatThrownBy {
            jobDlqManagementAction.ScanJobs(ScanForJobsRequest(queue = "not-exist_dlq"))
        }.isNotFound()
    }

    @Test
    fun `deleting jobs from a queue that doesn't exist will lead to a 404`() {
        assertThatThrownBy {
            jobDlqManagementAction.DeleteJobs(DeleteJobsRequest(queue = "not-exist_dlq", rawJobs = "[]"))
        }.isNotFound()
    }

    @Test
    fun `reenqueue-ing jobs to a queue that does not exist will lead to a 404`() {
        assertThatThrownBy {
            jobDlqManagementAction.ReenqueueJobs(ReenqueueJobsRequest(queue = "not-exist_dlq", rawJobs = "[]"))
        }.isNotFound()
    }

    @Test
    fun `queue name is required when scanning jobs`() {
        assertThatThrownBy {
            jobDlqManagementAction.ScanJobs(ScanForJobsRequest())
        }.isBadRequest("queue is required")
    }

    @Test
    fun `property keys cannot be null when scanning jobs`() {
        assertThatThrownBy {
            jobDlqManagementAction.ScanJobs(
                ScanForJobsRequest(
                    queue = "test_dlq",
                    jobPropertiesToMatch = listOf(
                        ScanForJobsRequest.Property(null, "value"),
                    ),
                ),
            )
        }.isBadRequest("jobPropertiesToMatch must have non-null keys")
    }

    @Test
    fun `queue name is required when deleting jobs`() {
        assertThatThrownBy {
            jobDlqManagementAction.DeleteJobs(DeleteJobsRequest(rawJobs = "[]"))
        }.isBadRequest("queue is required")
    }

    @Test
    fun `rawJobs is required when deleting jobs`() {
        assertThatThrownBy {
            jobDlqManagementAction.DeleteJobs(DeleteJobsRequest(queue = "test_dlq"))
        }.isBadRequest("rawJobs is required")
    }

    @Test
    fun `queue name is required when reenqueueing jobs`() {
        assertThatThrownBy {
            jobDlqManagementAction.ReenqueueJobs(ReenqueueJobsRequest(rawJobs = "[]"))
        }.isBadRequest("queue is required")
    }

    @Test
    fun `rawJobs is required when reenqueuing jobs`() {
        assertThatThrownBy {
            jobDlqManagementAction.ReenqueueJobs(ReenqueueJobsRequest(queue = "test_dlq"))
        }.isBadRequest("rawJobs is required")
    }

    @Test
    fun `scanning empty DLQ will return empty list`() {
        assertThat(
            jobDlqManagementAction.ScanJobs(ScanForJobsRequest(queue = "test_dlq")),
        ).isEqualTo(ScanForJobsResponse(jobs = "[]"))
    }

    @Test
    fun `will list all DLQs configured`() {
        assertThat(jobDlqManagementAction.ListDlqs(ListDlqsRequest()).dlqNames)
            .containsExactlyInAnyOrder("test_dlq", "test-management_dlq")
    }

    @TagProductArea(ProductArea.TEST)
    private class TestManagementJob : MqJob

    @Singleton
    @TagProductArea(ProductArea.TEST)
    private class TestManagementJobHandler @Inject constructor() : JobHandler<TestManagementJob> {
        override fun handle(job: TestManagementJob): JobRun {
            TODO("Not yet implemented")
        }
    }
}
