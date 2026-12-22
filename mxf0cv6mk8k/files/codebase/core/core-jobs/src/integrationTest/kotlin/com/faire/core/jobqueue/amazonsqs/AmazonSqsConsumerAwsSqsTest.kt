package com.faire.core.jobqueue.amazonsqs

import com.faire.core.executors.FakeScheduledExecutorService
import com.faire.core.jobqueue.ForSqsConsumerDispatch
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.amazonsqs.AmazonSqsInitializer.Companion.VISIBILITY_TIMEOUT_BUFFER_SECONDS
import com.faire.core.jobqueue.amazonsqs.AmazonSqsInitializer.Companion.VISIBILITY_TIMEOUT_SECONDS
import com.faire.core.jobqueue.amazonsqs.TestJob.Companion.TEST_JOB_CONFIG
import com.faire.core.jobqueue.asProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.FairePersistenceTestRule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.JOBS)
internal class AmazonSqsConsumerAwsSqsTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .withoutSchemaValidation()
        .extraModules(AmazonSqsConsumerTestModule())
        .build()

    @Inject
    private lateinit var consumerFactory: AmazonSqsConsumer.Factory

    @Inject
    private lateinit var amazonSqsInitializer: AmazonSqsInitializer

    @Inject
    private lateinit var jobPublisher: JobPublisher

    @Inject
    private lateinit var inMemorySqsClient: InMemoryAmazonSqs

    @Inject
    private lateinit var inMemoryJobs: InMemoryJobs

    @Inject
    private lateinit var clock: TestClock

    @Inject
    @ForSqsConsumerDispatch
    private lateinit var scheduledExecutorService: FakeScheduledExecutorService

    @Inject
    private lateinit var jobHandler: TestJobHandler

    private lateinit var consumer: AmazonSqsConsumer
    private lateinit var queueUrl: String

    @Before
    fun setup() {
        amazonSqsInitializer.createQueues("test", "test")
        queueUrl = TEST_JOB_CONFIG.queueUrl!!
        consumer = consumerFactory.get(TEST_JOB_CONFIG, jobHandler.asProvider())
        consumer.batchSize = AmazonSqsConsumer.MAX_BATCH_SIZE
    }

    @After
    fun tearDown() {
        TEST_JOB_CONFIG.queueUrl = null
        TEST_JOB_CONFIG.deadLetterQueueUrl = null
    }

    @Test
    fun `failed publish throws exception`() {
        inMemorySqsClient.failNextSend = true
        assertThatThrownBy {
            jobPublisher.publish(TestJob())
        }.isNotNull()
        assertThat(consumer.receiveMessages()).isEmpty()
    }

    @Test
    fun `visibility is refreshed for long job`() {
        jobPublisher.publish(TestJob())
        jobHandler.handleBodies.add {
            assertThat(inMemoryJobs.pendingMessagesForQueue(queueUrl)).isEmpty()

            clock.advance(VISIBILITY_TIMEOUT_SECONDS - VISIBILITY_TIMEOUT_BUFFER_SECONDS - 1, TimeUnit.SECONDS)
            scheduledExecutorService.tick()
            assertThat(inMemoryJobs.pendingMessagesForQueue(queueUrl)).isEmpty()

            clock.advance(1, TimeUnit.SECONDS)
            scheduledExecutorService.tick()
            val pendingJobs = inMemoryJobs.pendingMessagesForQueue(queueUrl)
            assertThat(pendingJobs).hasSize(1)

            // After lease extender runs, the delay is pushed back.
            assertThat(pendingJobs.single().runAt)
                .isEqualTo(clock.currentInstant().plusSeconds(VISIBILITY_TIMEOUT_SECONDS.toLong()))
        }

        consumer.runOnce()
        assertThat(jobHandler.handles).isEqualTo(1)
    }

    @Test
    fun `visibility is refreshed earlier for second job after long job first`() {
        jobPublisher.publish(TestJob())
        jobHandler.handleBodies.add {
            clock.advance(VISIBILITY_TIMEOUT_SECONDS / 2L, TimeUnit.SECONDS)
        }

        jobPublisher.publish(TestJob())
        jobHandler.handleBodies.add {
            scheduledExecutorService.tick()
            assertThat(inMemoryJobs.pendingMessagesForQueue(queueUrl)).isEmpty()

            clock.advance(VISIBILITY_TIMEOUT_SECONDS / 2L - VISIBILITY_TIMEOUT_BUFFER_SECONDS, TimeUnit.SECONDS)
            scheduledExecutorService.tick()
            val pendingJobs = inMemoryJobs.pendingMessagesForQueue(queueUrl)
            assertThat(pendingJobs).hasSize(1)

            // After lease extender runs, the delay is pushed back.
            assertThat(pendingJobs.single().runAt)
                .isEqualTo(clock.currentInstant().plusSeconds(VISIBILITY_TIMEOUT_SECONDS.toLong()))
        }

        consumer.runOnce()

        assertThat(jobHandler.handles).isEqualTo(2)
        assertThat(consumer.batchSize).isEqualTo(1)
    }
}
