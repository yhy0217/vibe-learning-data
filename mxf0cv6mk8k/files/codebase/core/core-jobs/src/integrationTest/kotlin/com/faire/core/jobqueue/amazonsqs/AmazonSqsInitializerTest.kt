package com.faire.core.jobqueue.amazonsqs

import com.faire.cluster.leasing.NoopLeaseModule
import com.faire.core.jobqueue.NoopTicketedJobsModule
import com.faire.core.jobqueue.TestSessionDataProviderForJobsModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumer.Companion.TAG_JOB_PRIORITY
import com.faire.core.jobqueue.amazonsqs.AmazonSqsInitializer.Companion.TAG_DEPARTMENT
import com.faire.core.jobqueue.amazonsqs.AmazonSqsInitializer.Companion.TAG_ENV
import com.faire.core.jobqueue.amazonsqs.AmazonSqsInitializer.Companion.TAG_IS_DEADLETTER
import com.faire.core.jobqueue.amazonsqs.AmazonSqsInitializer.Companion.TAG_NAME
import com.faire.core.jobqueue.amazonsqs.AmazonSqsInitializer.Companion.TAG_SERVICE
import com.faire.core.jobqueue.amazonsqs.TestJob.Companion.TEST_JOB_SINGLETON_CONFIG
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.FairePersistenceTestRule
import com.faire.settings.DefaultSettingsModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Rule
import org.junit.Test
import kotlin.concurrent.thread

@TagProductArea(ProductArea.JOBS)
internal class AmazonSqsInitializerTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            AmazonSqsTestModule(testJobConfigs = listOf(TEST_JOB_SINGLETON_CONFIG)),
            DefaultSettingsModule(),
            NoopTicketedJobsModule,
            TestSessionDataProviderForJobsModule,
            NoopLeaseModule,
        )
        .build()

    @Inject
    private lateinit var amazonSqsInitializer: AmazonSqsInitializer

    @Inject
    private lateinit var inMemorySqsClient: InMemoryAmazonSqs

    @Inject
    private lateinit var clock: TestClock

    @After
    fun tearDown() {
        TEST_JOB_SINGLETON_CONFIG.queueUrl = null
        TEST_JOB_SINGLETON_CONFIG.deadLetterQueueUrl = null
    }

    @Test
    fun `tag new queues`() {
        amazonSqsInitializer.createQueues("development", "service")
        amazonSqsInitializer.tagQueues("development", "service")
        assertThat(inMemorySqsClient.queueTags.getValue(TEST_JOB_SINGLETON_CONFIG.queueUrl!!)).isEqualTo(
            mapOf(
                TAG_ENV to "development",
                TAG_NAME to "test",
                TAG_DEPARTMENT to "engineering",
                TAG_SERVICE to "service",
                TAG_JOB_PRIORITY to JobPriority.CRITICAL.toString(),
                TAG_IS_DEADLETTER to "false",
                "faire.pillar" to "epdd-foundations",
                "faire.pod" to "platform-performance-and-insights",
                "faire.product_area" to "jobs",
                "faire.oncall" to "platform",
            ),
        )
        assertThat(inMemorySqsClient.queueTags.getValue(TEST_JOB_SINGLETON_CONFIG.deadLetterQueueUrl!!)).isEqualTo(
            mapOf(
                TAG_ENV to "development",
                TAG_NAME to "test",
                TAG_DEPARTMENT to "engineering",
                TAG_SERVICE to "service",
                TAG_JOB_PRIORITY to JobPriority.CRITICAL.toString(),
                TAG_IS_DEADLETTER to "true",
                "faire.pillar" to "epdd-foundations",
                "faire.pod" to "platform-performance-and-insights",
                "faire.product_area" to "jobs",
                "faire.oncall" to "platform",
            ),
        )
        assertThat(inMemorySqsClient.tagQueueCalls).isGreaterThanOrEqualTo(2)
    }

    @Test
    fun `tag existing queues noop`() {
        amazonSqsInitializer.createQueues("development", "service")
        amazonSqsInitializer.tagQueues("development", "service")

        // we expect there to be _at least_ two queues as we install them. However, there may be more queues for other
        // features outside our control/concern in this test.
        val tagQueueCallsAfterInitialization = inMemorySqsClient.tagQueueCalls
        assertThat(tagQueueCallsAfterInitialization).isGreaterThanOrEqualTo(2)

        // It's fine to have additional tags.
        inMemorySqsClient.queueTags[TEST_JOB_SINGLETON_CONFIG.queueUrl!!] =
            inMemorySqsClient.queueTags.getValue(TEST_JOB_SINGLETON_CONFIG.queueUrl!!) + mapOf("unknown" to "tag")
        amazonSqsInitializer.tagQueues("development", "service")
        assertThat(inMemorySqsClient.tagQueueCalls).isEqualTo(tagQueueCallsAfterInitialization) // noop
    }

    @Test
    fun `tag existing queues needs update`() {
        amazonSqsInitializer.createQueues("development", "service")
        amazonSqsInitializer.tagQueues("development", "service")

        // we expect there to be _at least_ two queues as we install them. However, there may be more queues for other
        // features outside our control/concern in this test.
        val tagQueueCallsAfterInitialization = inMemorySqsClient.tagQueueCalls
        assertThat(tagQueueCallsAfterInitialization).isGreaterThanOrEqualTo(2)

        inMemorySqsClient.queueTags[TEST_JOB_SINGLETON_CONFIG.queueUrl!!] =
            inMemorySqsClient.queueTags.getValue(TEST_JOB_SINGLETON_CONFIG.queueUrl!!) + mapOf("Environment" to "staging")
        amazonSqsInitializer.tagQueues("development", "service")
        assertThat(inMemorySqsClient.tagQueueCalls).isEqualTo(tagQueueCallsAfterInitialization + 1)
    }

    @Test
    fun `retry until urls are available`() {
        val tagger = thread {
            amazonSqsInitializer.tagQueues("development", "service")
        }
        // Sleep long enough to make the first attempt fail.
        clock.advance(1000L)
        assertThat(inMemorySqsClient.tagQueueCalls).isEqualTo(0)
        amazonSqsInitializer.createQueues("development", "service")
        tagger.join()
        assertThat(inMemorySqsClient.tagQueueCalls).isGreaterThanOrEqualTo(2)
    }

    @Test
    fun `start and stop consumers`() {
        amazonSqsInitializer.startConsumers()
        amazonSqsInitializer.stopConsumers()
    }
}
