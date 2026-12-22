package com.faire.core.jobqueue.amazonsqs

import com.faire.api.isInstanceOf
import com.faire.common.TestRandoms
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumer.Companion.OPT_MESSAGE_HANDLER
import com.faire.core.jobqueue.amazonsqs.TestJob.Companion.TEST_JOB_CONFIG
import com.faire.core.jobqueue.asProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.FairePersistenceTestRule
import com.faire.settings.JobSettings
import com.faire.settings.SettingsMutator
import com.faire.test.FaireTestRule
import io.opentracing.mock.MockTracer
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.JOBS)
internal class AmazonSqsConsumerDelaysTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .withoutSchemaValidation()
        .extraModules(AmazonSqsConsumerTestModule())
        .build()

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var consumerFactory: AmazonSqsConsumer.Factory

    @Inject
    private lateinit var randoms: TestRandoms

    @Inject
    private lateinit var tracer: MockTracer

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
    private lateinit var delayerClient: FakeDelayerClient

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
    fun `delayed publish`() {
        jobPublisher.publish(TestJob(), Duration.ofSeconds(2))

        // Nothing after 1 second.
        clock.advance(1_000L)
        assertThat(consumer.receiveMessages()).isEmpty()
        // Something after another 1 second, with another second for buffer.
        clock.advance(2_000L)
        assertThat(consumer.receiveMessages()).hasSize(1)
    }

    @Test
    fun `message delay`() {
        val beforeHandle = clock.currentTimeMillis()

        jobPublisher.publish(TestJob(sleep = 100L))
        jobPublisher.publish(TestJob(sleep = 100L))
        consumer.runOnce()

        val now = clock.currentTimeMillis()

        assertThat(jobHandler.handles).isEqualTo(2)
        assertThat(now - beforeHandle).isEqualTo(202L) // 200 ms on jobs and 2 ms on delay
        assertThat(consumer.receiveMessages()).isEmpty()
    }

    @Test
    fun `message delay configuration`() {
        randoms.enqueueNextLongValues(0)

        jobPublisher.publish(
            TestJob(
                status = JobRun.tryLater(
                    duration = Duration.ofSeconds(100L),
                    message = "intentionally delayed",
                ),
            ),
        )

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)

        consumer.handleMessage(messages.single(), clock.createStopwatch())

        val spans = tracer.finishedSpans()
        assertThat(spans).hasSize(2)

        val span = spans[1]
        assertThat(span.operationName()).isEqualTo(OPT_MESSAGE_HANDLER)
        assertThat(span.tags()[AmazonSqsConsumer.TAG_JOB_RETRY_DELAY]).isEqualTo(100)

        // Job should be running in 100 seconds from now. Bump the clock up to just before, should still be no job.
        clock.advance(99L, TimeUnit.SECONDS)
        assertThat(consumer.receiveMessages()).isEmpty()

        // Bump it ahead another second, which should hit the 100 second delay and cause this job to get picked up.
        clock.advance(1L, TimeUnit.SECONDS)
        assertThat(consumer.receiveMessages()).hasSize(1)
    }

    @Test
    fun `message delay configuration with backoff`() {
        randoms.enqueueNextLongValues(0)

        jobPublisher.publish(
            TestJob(
                status = JobRun.tryLater(
                    duration = Duration.ofMillis(1L),
                    message = "intentionally delayed",
                ),
            ),
        )

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)

        consumer.handleMessage(messages.single(), clock.createStopwatch())

        val spans = tracer.finishedSpans()
        assertThat(spans).hasSize(2)

        val span = spans[1]
        assertThat(span.operationName()).isEqualTo(OPT_MESSAGE_HANDLER)
        assertThat(span.tags()[AmazonSqsConsumer.TAG_JOB_RETRY_DELAY]).isEqualTo(2)

        // Job is delayed 1 millisecond, so advance past that a bit. Shouldn't be picked up though, because the backoff
        // algorithm starts at 2 seconds.
        clock.advance(3L, TimeUnit.MILLISECONDS)
        assertThat(consumer.receiveMessages()).isEmpty()

        // Skip ahead the 2 seconds and confirm that the message is now picked up
        clock.advance(2L, TimeUnit.SECONDS)
        assertThat(consumer.receiveMessages()).hasSize(1)
    }

    @Test
    fun `no message delay`() {
        randoms.enqueueNextLongValues(0)

        jobPublisher.publish(TestJob(status = JobRun.tryLater("intentionally delayed")))

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)

        consumer.handleMessage(messages.single(), clock.createStopwatch())

        val spans = tracer.finishedSpans()
        assertThat(spans).hasSize(2)

        val span = spans[1]
        assertThat(span.operationName()).isEqualTo(OPT_MESSAGE_HANDLER)
        assertThat(span.tags()[AmazonSqsConsumer.TAG_JOB_RETRY_DELAY]).isEqualTo(2)

        // Advance a bit
        clock.advance(3L, TimeUnit.MILLISECONDS)
        assertThat(consumer.receiveMessages()).isEmpty()

        // Skip ahead the 2 seconds and confirm that the message is now picked up
        clock.advance(2L, TimeUnit.SECONDS)
        assertThat(consumer.receiveMessages()).hasSize(1)
    }

    @Test
    fun `delays over 15 minutes goes to delayer service`() {
        settingsMutator.writeSingleValue(JobSettings.MAX_DELAY_TO_SEND_TO_DELAYER_SECONDS, 950)

        jobPublisher.publish(TestJob(), Duration.ofSeconds(900))
        jobPublisher.publish(TestJob(), Duration.ofSeconds(901))

        with(delayerClient.publishedJobs.single()) {
            assertThat(delaySeconds).isEqualTo(901)
            assertThat(queueUrl).isEqualTo(TEST_JOB_CONFIG.queueUrl)
            assertThat(jobJson).isEqualTo(
                """{"status":{"state":"DONE"},"x":0,"s":"","camel_case":"","sleep":0}""",
            )
        }

        clock.advance(org.joda.time.Duration.standardSeconds(900))
        assertThat(consumer.receiveMessages()).hasSize(1)
    }

    @Test
    fun `delays over 15 minutes are not allowed when delayer disabled`() {
        settingsMutator.writeSingleValue(JobSettings.MAX_DELAY_TO_SEND_TO_DELAYER_SECONDS, 0)

        assertThatThrownBy {
            jobPublisher.publish(TestJob(), Duration.ofSeconds(901))
        }.isInstanceOf<IllegalArgumentException>()

        assertThat(delayerClient.publishedJobs).isEmpty()
    }

    @Test
    fun `batched delays over 15 minutes goes to delayer service`() {
        settingsMutator.writeSingleValue(JobSettings.MAX_DELAY_TO_SEND_TO_DELAYER_SECONDS, 950)

        jobPublisher.publishBatch(
            listOf(
                JobWithDelay(TestJob(), Duration.ofSeconds(900)),
                JobWithDelay(TestJob(), Duration.ofSeconds(901)),
            ),
        )

        // Only first went to SQS, others to delayer
        clock.advance(901_000L)
        assertThat(consumer.receiveMessages()).hasSize(1)

        assertThat(delayerClient.publishedJobs).hasSize(1)

        with(delayerClient.publishedJobs.single()) {
            assertThat(delaySeconds).isEqualTo(901)
            assertThat(queueUrl).isEqualTo(TEST_JOB_CONFIG.queueUrl)
            assertThat(jobJson).isEqualTo(
                """{"status":{"state":"DONE"},"x":0,"s":"","camel_case":"","sleep":0}""",
            )
        }
    }

    @Test
    fun `batched delays over 15 minutes are not allowed when delayer disabled`() {
        settingsMutator.writeSingleValue(JobSettings.MAX_DELAY_TO_SEND_TO_DELAYER_SECONDS, 0)

        assertThatThrownBy {
            jobPublisher.publishBatch(
                listOf(
                    JobWithDelay(TestJob(), Duration.ofSeconds(901)),
                ),
            )
        }.isInstanceOf<IllegalArgumentException>()

        assertThat(delayerClient.publishedJobs).isEmpty()
    }

    @Test
    fun `failed partial batch delayed publish throws exception`() {
        inMemorySqsClient.failNextBatchSendFirstJob = true

        assertThatThrownBy {
            jobPublisher.publishBatch(
                (1..11).map {
                    JobWithDelay(TestJob(), Duration.ofSeconds(1))
                },
            )
        }.hasMessageContaining("Job publishing failed")

        // Remaining jobs in first batch are received, ie 9 out of 10. Second batch is not attempted.
        assertThat(inMemoryJobs.pendingMessagesForQueue(queueUrl)).hasSize(9)
    }
}
