package com.faire.core.jobqueue.amazonsqs

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.jobqueue.amazonsqs.AmazonSqsInitializer.Companion.VISIBILITY_TIMEOUT_SECONDS
import com.faire.core.jobqueue.amazonsqs.TestJob.Companion.TEST_JOB_CONFIG
import com.faire.core.jobqueue.asProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Duration

@TagProductArea(ProductArea.JOBS)
internal class AmazonSqsConsumerBatchTest {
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
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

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
    fun `failed partial batch publish logs error`() {
        inMemorySqsClient.failNextBatchSendFirstJob = true

        transactor.callPrimary {
            repeat(11) { i ->
                jobPublisher.publish(TestJob(x = i))
            }
        }

        // Post commit tasks don't throw, only log
        val errorLog = TestErrorAppender.removeLastMessageContaining {
            it.message.contains("Failed to execute post commit task")
        }
        assertThat(errorLog!!.throwable!!.message).contains("Job publishing failed")

        // Remaining jobs in first batch are received, ie 9 out of 10. Second batch is not attempted.
        assertThat(inMemoryJobs.pendingMessagesForQueue(queueUrl)).hasSize(9)
    }

    @Test
    fun `batched delayed publish`() {
        jobPublisher.publishBatch(
            listOf(
                JobWithDelay(TestJob(), Duration.ofSeconds(0)),
                JobWithDelay(TestJob(), Duration.ofSeconds(2)),
                JobWithDelay(TestJob(), Duration.ofSeconds(2)),
            ),
        )

        clock.advance(1_000L)
        assertThat(consumer.receiveMessages()).hasSize(1)
        clock.advance(2_000L)
        assertThat(consumer.receiveMessages()).hasSize(2)
    }

    @Test
    fun `batch size is adjusted based on average running time of previous batch`() {
        jobPublisher.publish(TestJob(sleep = 1_000L))
        jobPublisher.publish(TestJob(sleep = 59_000L))

        consumer.runOnce()

        assertThat(jobHandler.handles).isEqualTo(2)
        assertThat(consumer.batchSize).isEqualTo(2)
    }

    @Test
    fun `batch size adjustment doesn't consider jobs that are ignored due to timeout`() {
        jobPublisher.publish(TestJob(sleep = VISIBILITY_TIMEOUT_SECONDS * 1000 / 2L))
        jobPublisher.publish(TestJob(sleep = VISIBILITY_TIMEOUT_SECONDS * 1000 / 2L))
        jobPublisher.publish(TestJob(sleep = 0L))
        jobPublisher.publish(TestJob(sleep = 0L))

        consumer.runOnce()

        assertThat(jobHandler.handles).isEqualTo(2)
        assertThat(consumer.batchSize).isEqualTo(1)
    }

    @Test
    fun `batch size does not exceed max batch size`() {
        jobPublisher.publish(TestJob(sleep = 1L))
        jobPublisher.publish(TestJob(sleep = 1L))

        consumer.runOnce()

        assertThat(jobHandler.handles).isEqualTo(2)
        assertThat(consumer.batchSize).isEqualTo(AmazonSqsConsumer.MAX_BATCH_SIZE)
    }

    @Test
    fun `batch size shrinks if a batch is slower than the previous one`() {
        repeat(AmazonSqsConsumer.MAX_BATCH_SIZE) {
            // This timeout should cause the batch size calculation to always hit max batch size
            // Multiplied by 1000 to convert to milliseconds
            jobPublisher.publish(TestJob(sleep = VISIBILITY_TIMEOUT_SECONDS * 1_000L / 2L / AmazonSqsConsumer.MAX_BATCH_SIZE))
        }

        consumer.runOnce()

        assertThat(jobHandler.handles).isEqualTo(AmazonSqsConsumer.MAX_BATCH_SIZE)
        assertThat(consumer.batchSize).isEqualTo(AmazonSqsConsumer.MAX_BATCH_SIZE)

        jobHandler.handles = 0
        repeat(AmazonSqsConsumer.MAX_BATCH_SIZE) {
            // This timeout should cause the batch size calculation to be half of the max batch size
            // Multiplied by 1000 to convert to milliseconds
            jobPublisher.publish(TestJob(sleep = VISIBILITY_TIMEOUT_SECONDS * 1_000L / AmazonSqsConsumer.MAX_BATCH_SIZE))
        }

        consumer.runOnce()

        // Batch size should only depend on the most recent batch
        assertThat(jobHandler.handles).isEqualTo(AmazonSqsConsumer.MAX_BATCH_SIZE)
        assertThat(consumer.batchSize).isEqualTo(AmazonSqsConsumer.MAX_BATCH_SIZE / 2)
    }
}
