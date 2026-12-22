package com.faire.core.jobqueue.amazonsqs

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumer.Companion.OPT_JOB_RUN
import com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumer.Companion.OPT_MESSAGE_HANDLER
import com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumer.Companion.TAG_JOB_STATE
import com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumer.Companion.TAG_MESSAGE_BODY
import com.faire.core.jobqueue.amazonsqs.TestJob.Companion.TEST_JOB_CONFIG
import com.faire.core.jobqueue.amazonsqs.metrics.DeadLetterHitsMetric
import com.faire.core.jobqueue.amazonsqs.metrics.MessageHandlerHitsMetric
import com.faire.core.jobqueue.amazonsqs.metrics.MessageHandlerHitsMetric.ErrorTypeLabel
import com.faire.core.jobqueue.amazonsqs.metrics.MessageTimeInQueueMetric
import com.faire.core.jobqueue.amazonsqs.metrics.MessageTimeInQueueSloMetric
import com.faire.core.jobqueue.asProvider
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.LoggingMdc.JOB_CLASS_NAME_KEY
import com.faire.core.logging.LoggingMdc.JOB_QUEUE_NAME_KEY
import com.faire.core.logging.LoggingMdc.ROOT_OPERATION_ID_KEY
import com.faire.core.logging.LoggingMdc.ROOT_OPERATION_TYPE_KEY
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.time.TestClock
import com.faire.core.tracing.operation
import com.faire.persistence.FairePersistenceTestRule
import com.faire.test.FaireTestRule
import com.google.gson.Gson
import io.opentracing.mock.MockTracer
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.JOBS)
internal class AmazonSqsConsumerMetricsTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .withoutSchemaValidation()
        .extraModules(AmazonSqsConsumerTestModule())
        .build()

    @Inject
    private lateinit var consumerFactory: AmazonSqsConsumer.Factory

    @Inject
    private lateinit var tracer: MockTracer

    @Inject
    private lateinit var amazonSqsInitializer: AmazonSqsInitializer

    @Inject
    private lateinit var jobPublisher: JobPublisher

    @Inject
    private lateinit var gson: Gson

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
    fun `job tracing`() {
        jobPublisher.publish(TestJob())

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)
        consumer.handleMessage(messages.single(), clock.createStopwatch())

        assertThat(jobHandler.handles).isEqualTo(1)

        assertThat(tracer.finishedSpans().map { it.operationName() }).isEqualTo(
            listOf(OPT_JOB_RUN, OPT_MESSAGE_HANDLER),
        )
        val messageSpan = tracer.finishedSpans()[1]
        val jobSpan = tracer.finishedSpans()[0]

        // Ensure that the job run span is a child of the message handler.
        assertThat(jobSpan.parentId()).isEqualTo(messageSpan.context().spanId())

        assertThat(messageSpan.tags()[JOB_QUEUE_NAME_KEY]).isEqualTo(TEST_JOB_CONFIG.queueName)
        assertThat(messageSpan.tags()[JOB_CLASS_NAME_KEY]).isEqualTo(jobHandler::class.java.name)
        assertThat(messageSpan.tags()[TAG_JOB_STATE]).isEqualTo(RunState.DONE.name)

        // Captured (short) jobs have full JSON message body as debug.
        assertThat(gson.fromJson(messageSpan.tags()[TAG_MESSAGE_BODY].toString(), TestJob::class.java).x).isEqualTo(0)

        assertThat(consumer.receiveMessages()).isEmpty()
    }

    @Test
    fun `root operation is carried from the publisher onto the job handler`() {
        LoggingMdc.operation(
            tracer,
            operation = "Backfill",
            rootOperationId = "TestBackfill::123",
            rootOperationType = "Backfill",
        ) {
            jobPublisher.publish(TestJob())
        }

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)
        consumer.handleMessage(messages.single(), clock.createStopwatch())

        val messageSpan = tracer.finishedSpans().single { it.operationName() == OPT_MESSAGE_HANDLER }
        assertThat(messageSpan.tags()[ROOT_OPERATION_ID_KEY]).isEqualTo("TestBackfill::123")
        assertThat(messageSpan.tags()[ROOT_OPERATION_TYPE_KEY]).isEqualTo("Backfill")
    }

    @Test
    fun `job metrics on success`() {
        // message needs a sent_at
        jobPublisher.publish(TestJob())
        clock.advance(120_000) // 2 minutes
        val messages = consumer.receiveMessages()
        consumer.handleMessage(messages.single(), clock.createStopwatch())

        assertThatMetric(MessageHandlerHitsMetric)
            .withLabelsFrom(ProductArea.JOBS)
            .withLabels(
                MessageHandlerHitsMetric.Labels.RESOURCE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageHandlerHitsMetric.Labels.QUEUE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageHandlerHitsMetric.Labels.JOB_NAME withValue TestJobHandler::class.qualifiedName!!,
                MessageHandlerHitsMetric.Labels.ERROR withValue false,
                MessageHandlerHitsMetric.Labels.ERROR_TYPE withValue ErrorTypeLabel.UNKNOWN,
                MessageHandlerHitsMetric.Labels.JOB_STATE withValue RunState.DONE,
                MessageHandlerHitsMetric.Labels.QUEUE_PRIORITY withValue TEST_JOB_CONFIG.priority,
            ).hasCountOf(1)

        assertThatMetric(MessageTimeInQueueMetric)
            .withLabelsFrom(ProductArea.JOBS)
            .withLabels(
                MessageTimeInQueueMetric.Labels.RESOURCE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageTimeInQueueMetric.Labels.QUEUE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageTimeInQueueMetric.Labels.JOB_NAME withValue TestJobHandler::class.qualifiedName!!,
            )
            .hasCountOf(1)
            .hasSumValueOf(120_000.0)

        assertThatMetric(MessageTimeInQueueSloMetric)
            .withLabelsFrom(ProductArea.JOBS)
            .withLabels(
                MessageTimeInQueueSloMetric.Labels.RESOURCE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageTimeInQueueSloMetric.Labels.QUEUE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageTimeInQueueSloMetric.Labels.JOB_NAME withValue TestJobHandler::class.qualifiedName!!,
            )
            .hasValueOf(120.0 / 100.0) // slo is 100 seconds
    }

    @Test
    fun `job metrics on retry`() {
        jobPublisher.publish(TestJob(status = JobRun.retry()))
        clock.advance(120_000) // 2 minutes
        val messages = consumer.receiveMessages()
        consumer.handleMessage(messages.single(), clock.createStopwatch())

        assertThatMetric(MessageHandlerHitsMetric)
            .withLabelsFrom(ProductArea.JOBS)
            .withLabels(
                MessageHandlerHitsMetric.Labels.RESOURCE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageHandlerHitsMetric.Labels.QUEUE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageHandlerHitsMetric.Labels.JOB_NAME withValue TestJobHandler::class.qualifiedName!!,
                MessageHandlerHitsMetric.Labels.ERROR withValue false,
                MessageHandlerHitsMetric.Labels.ERROR_TYPE withValue ErrorTypeLabel.UNKNOWN,
                MessageHandlerHitsMetric.Labels.JOB_STATE withValue RunState.RETRY,
                MessageHandlerHitsMetric.Labels.QUEUE_PRIORITY withValue TEST_JOB_CONFIG.priority,
            ).hasCountOf(1)

        assertThatMetric(MessageTimeInQueueMetric)
            .withLabelsFrom(ProductArea.JOBS)
            .withLabels(
                MessageTimeInQueueMetric.Labels.RESOURCE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageTimeInQueueMetric.Labels.QUEUE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageTimeInQueueMetric.Labels.JOB_NAME withValue TestJobHandler::class.qualifiedName!!,
            )
            .hasCountOf(1)
            .hasSumValueOf(120_000.0)

        assertThatMetric(MessageTimeInQueueSloMetric)
            .withLabelsFrom(ProductArea.JOBS)
            .withLabels(
                MessageTimeInQueueSloMetric.Labels.RESOURCE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageTimeInQueueSloMetric.Labels.QUEUE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageTimeInQueueSloMetric.Labels.JOB_NAME withValue TestJobHandler::class.qualifiedName!!,
            )
            .hasValueOf(120.0 / 100.0) // slo is 100 seconds
    }

    @Test
    fun `job metrics on aborted`() {
        jobPublisher.publish(TestJob(status = JobRun.abort("Invalid Job, we tried 10 times")))
        clock.advance(120_000) // 2 minutes
        val messages = consumer.receiveMessages()
        consumer.handleMessage(messages.single(), clock.createStopwatch())
        TestErrorAppender.removeLastMessageContaining {
            it.message.contains("Invalid Job, we tried 10 times")
        }

        assertThatMetric(MessageHandlerHitsMetric)
            .withLabelsFrom(ProductArea.JOBS)
            .withLabels(
                MessageHandlerHitsMetric.Labels.RESOURCE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageHandlerHitsMetric.Labels.QUEUE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageHandlerHitsMetric.Labels.JOB_NAME withValue TestJobHandler::class.qualifiedName!!,
                MessageHandlerHitsMetric.Labels.ERROR withValue true,
                MessageHandlerHitsMetric.Labels.ERROR_TYPE withValue ErrorTypeLabel.UNKNOWN,
                MessageHandlerHitsMetric.Labels.JOB_STATE withValue RunState.ABORTED,
                MessageHandlerHitsMetric.Labels.QUEUE_PRIORITY withValue TEST_JOB_CONFIG.priority,
            ).hasCountOf(1)

        assertThatMetric(MessageTimeInQueueMetric)
            .withLabelsFrom(ProductArea.JOBS)
            .withLabels(
                MessageTimeInQueueMetric.Labels.RESOURCE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageTimeInQueueMetric.Labels.QUEUE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageTimeInQueueMetric.Labels.JOB_NAME withValue TestJobHandler::class.qualifiedName!!,
            )
            .hasCountOf(1)
            .hasSumValueOf(120_000.0)

        assertThatMetric(MessageTimeInQueueSloMetric)
            .withLabelsFrom(ProductArea.JOBS)
            .withLabels(
                MessageTimeInQueueSloMetric.Labels.RESOURCE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageTimeInQueueSloMetric.Labels.QUEUE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageTimeInQueueSloMetric.Labels.JOB_NAME withValue TestJobHandler::class.qualifiedName!!,
            )
            .hasValueOf(120.0 / 100.0) // slo is 100 seconds
    }

    @Test
    fun `job metrics on dead-letter`() {
        jobPublisher.publish(
            TestJob(
                status = JobRun.retry("retry for me!"),
                overrideProductArea = ProductArea.EVENTS,
            ),
        )

        clock.advance(2, TimeUnit.MINUTES)

        // Force the message to appear as if it was tried three times
        val messages = consumer.receiveMessages()
        val message = messages.single().copy { builder ->
            builder.attributesWithStrings(
                messages.single().attributesAsStrings()
                    + mapOf(APPROXIMATE_RECEIVE_COUNT.toString() to 100.toString()),
            )
        }

        consumer.handleMessage(message, clock.createStopwatch())
        TestErrorAppender.removeLastMessageContaining {
            it.message.contains("retry for me!")
        }

        assertThatMetric(DeadLetterHitsMetric)
            .withLabelsFrom(ProductArea.EVENTS) // overridden via TestJob
            .withLabels(
                DeadLetterHitsMetric.Labels.RESOURCE_NAME withValue TEST_JOB_CONFIG.queueName,
                DeadLetterHitsMetric.Labels.QUEUE_NAME withValue TEST_JOB_CONFIG.queueName,
                DeadLetterHitsMetric.Labels.QUEUE_PRIORITY withValue TEST_JOB_CONFIG.priority,
                DeadLetterHitsMetric.Labels.JOB_NAME withValue TestJobHandler::class.qualifiedName!!,
                DeadLetterHitsMetric.Labels.IDENTIFIER withValue "retry for me!",
            )
            .hasCountOf(1)
    }
}
