package com.faire.core.jobqueue.amazonsqs

import com.faire.cluster.leasing.NoopLeaseModule
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.NoopTicketedJobsModule
import com.faire.core.jobqueue.TestSessionDataProviderForJobsModule
import com.faire.core.jobqueue.amazonsqs.TestJob.Companion.TEST_JOB_SINGLETON_CONFIG
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.FairePersistenceTestRule
import com.faire.settings.DefaultSettingsModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.Rule
import org.junit.Test

/**
 * Regression test for the publish-only queue consumer-startup bug and the publish-only flag's
 * fail-fast contract.
 */
@TagProductArea(ProductArea.JOBS)
internal class AmazonSqsInitializerPublishOnlyTest {

    private class TestPublishOnlyJob : MqJob

    @TagProductArea(ProductArea.JOBS)
    @Singleton
    private class TestPublishOnlyJobHandler @Inject constructor() : JobHandler<TestPublishOnlyJob> {
        override fun handle(job: TestPublishOnlyJob): JobRun = JobRun.done()
    }

    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            // Full-mode config: AmazonSqsTestModule installs the standard installer for this one,
            // contributing both a queueConfigs entry and a handlersMapBinder entry.
            AmazonSqsTestModule(testJobConfigs = listOf(TEST_JOB_SINGLETON_CONFIG)),
            // Publish-only config: contributes a queueConfigs entry (publishOnly=true) but NO
            // handlersMapBinder entry. Goes through the builder so the publishOnly flag is set.
            AmazonSqsQueueConfig.builder<TestPublishOnlyJob>()
                .queueName("test-publish-only")
                .handlerClass<TestPublishOnlyJobHandler>()
                .messageDelayMillis(1L)
                .buildPublishOnlyModule(),
            DefaultSettingsModule(),
            NoopTicketedJobsModule,
            TestSessionDataProviderForJobsModule,
            NoopLeaseModule,
        )
        .build()

    @Inject
    private lateinit var amazonSqsInitializer: AmazonSqsInitializer

    @Test
    fun `startConsumers does not throw when a queue is in publish-only mode`() {
        amazonSqsInitializer.createQueues("development", "service")

        assertThatCode {
            amazonSqsInitializer.startConsumers()
            amazonSqsInitializer.stopConsumers()
        }.doesNotThrowAnyException()
    }

    @Test
    fun `AmazonSqsQueuePublishOnlyInstallerModule rejects configs that are not flagged publishOnly`() {
        // Direct construction with a publishOnly=false config bypasses the builder contract.
        // The installer must reject it so callers cannot accidentally route around the
        // publish-only flag and silently boot a service with an undrained queue.
        val unflaggedConfig = AmazonSqsQueueConfig(
            queueName = "test-unflagged",
            jobClass = TestPublishOnlyJob::class.java,
            handlerClass = TestPublishOnlyJobHandler::class.java,
            // publishOnly defaults to false
        )

        assertThatCode {
            AmazonSqsQueuePublishOnlyInstallerModule(unflaggedConfig)
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("publishOnly=true")
            .hasMessageContaining("buildPublishOnlyModule")
    }
}
