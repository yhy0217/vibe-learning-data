package com.faire.core.jobqueue.amazonsqs

import com.faire.core.encode.Gzip
import com.faire.core.env.ConfigVars
import com.faire.core.env.CoreConfigKey
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.jobqueue.amazonsqs.TestJob.Companion.TEST_JOB_CONFIG
import com.faire.core.jobqueue.asProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.FairePersistenceTestRule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Duration

@TagProductArea(ProductArea.JOBS)
internal class AmazonSqsConsumerLargeJobsTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .withoutSchemaValidation()
        .extraModules(AmazonSqsConsumerTestModule())
        .build()

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var consumerFactory: AmazonSqsConsumer.Factory

    @Inject
    private lateinit var amazonSqsInitializer: AmazonSqsInitializer

    @Inject
    private lateinit var jobPublisher: JobPublisher

    @Inject
    private lateinit var messageQueuePublisher: MessageQueuePublisher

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
    fun `large job is compressed`() {
        // Create a job that is larger than SQS can handle but will compress under that limit.
        val oversizeJob = TestJob(
            s = "x".repeat(messageQueuePublisher.maxSupportedMessageSize.toInt() + 1),
        )

        jobPublisher.publish(oversizeJob)
        val messages = consumer.receiveMessages()
        val message = messages.single()

        // We can decode the message body manually.
        Gzip.decodeFromBase64String(message.body())

        // Ensure the consumer decodes the message and handles the job.
        consumer.handleMessage(message, clock.createStopwatch())
        assertThat(jobHandler.handles).isEqualTo(1)
    }

    @Test
    fun `large job is uploaded to S3`() {
        // Create a job that is larger than SQS can handle
        val oversizeJob = TestJob(
            s = "x".repeat(messageQueuePublisher.maxSupportedMessageSize.toInt() + 1),
        )

        // Prevent job from being compressed to force it to be uploaded
        configVars.overrideConfigValue(CoreConfigKey.JOBS_COMPRESS_LARGE_MESSAGE, "false")
        configVars.overrideConfigValue(CoreConfigKey.JOBS_UPLOAD_LARGE_MESSAGE, "true")

        jobPublisher.publish(oversizeJob)
        val messages = consumer.receiveMessages()
        val message = messages.single()

        // Ensure the publisher replaced the job with an S3 URL
        assertThat(message.body()).startsWith("s3://")

        // Ensure the consumer downloads the original message and handles the job.
        consumer.handleMessage(message, clock.createStopwatch())
        assertThat(jobHandler.handles).isEqualTo(1)
    }

    @Test
    fun `large entry in a batch is uploaded to S3`() {
        // Create a job that is larger than SQS can handle
        val oversizeJob = TestJob(
            s = "x".repeat(messageQueuePublisher.maxSupportedMessageSize.toInt() + 1),
        )

        // Prevent job from being compressed to force it to be uploaded
        configVars.overrideConfigValue(CoreConfigKey.JOBS_COMPRESS_LARGE_MESSAGE, "false")
        configVars.overrideConfigValue(CoreConfigKey.JOBS_UPLOAD_LARGE_MESSAGE, "true")

        jobPublisher.publishBatch(
            listOf(
                JobWithDelay(oversizeJob, Duration.ofSeconds(0)),
                JobWithDelay(TestJob(), Duration.ofSeconds(0)),
            ),
        )

        assertThat(consumer.receiveMessages()).hasSize(2)
    }
}
