package com.faire.core.jobqueue.amazonsqs

import com.faire.common.TestRandoms
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumer.Companion.OPT_MESSAGE_HANDLER
import com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumerTestModule.Companion.PRIORITY_JOB_CONFIG
import com.faire.core.jobqueue.amazonsqs.AmazonSqsConsumerTestModule.Companion.PriorityTestJob
import com.faire.core.jobqueue.amazonsqs.DiscardPolicy.DiscardIfTooOld
import com.faire.core.jobqueue.amazonsqs.TestJob.Companion.TEST_JOB_CONFIG
import com.faire.core.jobqueue.amazonsqs.metrics.DiscardedJobMetric
import com.faire.core.jobqueue.amazonsqs.metrics.MessageHandlerHitsMetric
import com.faire.core.jobqueue.amazonsqs.metrics.MessageHandlerHitsMetric.ErrorTypeLabel
import com.faire.core.jobqueue.asProvider
import com.faire.core.logging.ProductAreaTagProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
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
import java.sql.SQLTransientConnectionException
import java.time.Duration
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.JOBS)
internal class AmazonSqsConsumerHandlerBehaviourTest {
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
    fun `successful handle`() {
        jobPublisher.publish(TestJob())

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)
        consumer.handleMessage(messages.single(), clock.createStopwatch())

        assertThat(jobHandler.handles).isEqualTo(1)
        assertThat(consumer.receiveMessages()).isEmpty()
    }

    @Test
    fun `successful handle with multiple jobs on a shared handler`() {
        val priorityConsumer = consumerFactory.get(PRIORITY_JOB_CONFIG, jobHandler.asProvider())
        jobPublisher.publish(TestJob())

        consumer.handleMessage(consumer.receiveMessages().single(), clock.createStopwatch())
        assertThat(priorityConsumer.receiveMessages()).isEmpty()

        assertThat(jobHandler.handles).isEqualTo(1)
        assertThat(consumer.receiveMessages()).isEmpty()

        jobPublisher.publish(PriorityTestJob())
        priorityConsumer.handleMessage(priorityConsumer.receiveMessages().single(), clock.createStopwatch())
        assertThat(consumer.receiveMessages()).isEmpty()

        assertThat(jobHandler.handles).isEqualTo(2)
        assertThat(consumer.receiveMessages()).isEmpty()
        assertThat(priorityConsumer.receiveMessages()).isEmpty()
    }

    @Test
    fun `job aborted on AbortJobException`() {
        val message = "ABORTING VIA EXCEPTION"
        jobHandler.handleBodies.add {
            throw JobHandler.AbortJobException(message)
        }
        jobPublisher.publish(TestJob())
        clock.advance(120_000) // 2 minutes
        val messages = consumer.receiveMessages()
        consumer.handleMessage(messages.single(), clock.createStopwatch())
        TestErrorAppender.removeLastMessageContaining {
            it.message.contains(message)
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
    }

    @Test
    fun `job aborted on AbortJobException sets transient error type metric label when cause is transient`() {
        val message = "ABORTING VIA EXCEPTION"
        jobHandler.handleBodies.add {
            throw JobHandler.AbortJobException(message, SQLTransientConnectionException("db saturation"))
        }
        jobPublisher.publish(TestJob())
        clock.advance(120_000) // 2 minutes
        val messages = consumer.receiveMessages()
        consumer.handleMessage(messages.single(), clock.createStopwatch())
        TestErrorAppender.removeLastMessageContaining {
            it.message.contains(message)
        }

        assertThatMetric(MessageHandlerHitsMetric)
            .withLabelsFrom(ProductArea.JOBS)
            .withLabels(
                MessageHandlerHitsMetric.Labels.RESOURCE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageHandlerHitsMetric.Labels.QUEUE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageHandlerHitsMetric.Labels.JOB_NAME withValue TestJobHandler::class.qualifiedName!!,
                MessageHandlerHitsMetric.Labels.ERROR withValue true,
                MessageHandlerHitsMetric.Labels.ERROR_TYPE withValue ErrorTypeLabel.TRANSIENT,
                MessageHandlerHitsMetric.Labels.JOB_STATE withValue RunState.ABORTED,
                MessageHandlerHitsMetric.Labels.QUEUE_PRIORITY withValue TEST_JOB_CONFIG.priority,
            ).hasCountOf(1)
    }

    @Test
    fun `job skipped on SkipJobException`() {
        val message = "SKIPPING VIA EXCEPTION"
        jobHandler.handleBodies.add {
            throw JobHandler.SkipJobException(message)
        }
        jobPublisher.publish(TestJob())
        clock.advance(120_000) // 2 minutes
        val messages = consumer.receiveMessages()
        consumer.handleMessage(messages.single(), clock.createStopwatch())
        TestErrorAppender.removeLastMessageContaining {
            it.message.contains(message)
        }

        assertThatMetric(MessageHandlerHitsMetric)
            .withLabelsFrom(ProductArea.JOBS)
            .withLabels(
                MessageHandlerHitsMetric.Labels.RESOURCE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageHandlerHitsMetric.Labels.QUEUE_NAME withValue TEST_JOB_CONFIG.queueName,
                MessageHandlerHitsMetric.Labels.JOB_NAME withValue TestJobHandler::class.qualifiedName!!,
                MessageHandlerHitsMetric.Labels.ERROR withValue false,
                MessageHandlerHitsMetric.Labels.ERROR_TYPE withValue ErrorTypeLabel.UNKNOWN,
                MessageHandlerHitsMetric.Labels.JOB_STATE withValue RunState.SKIPPED,
                MessageHandlerHitsMetric.Labels.QUEUE_PRIORITY withValue TEST_JOB_CONFIG.priority,
            ).hasCountOf(1)
    }

    @Test
    fun `job succeeds when age does not exceed max age`() {
        val maxAgeHours = 1L
        val config = TEST_JOB_CONFIG.copy(discardPolicy = DiscardIfTooOld(org.joda.time.Duration.standardHours(maxAgeHours)))
            .apply {
                queueUrl = TEST_JOB_CONFIG.queueUrl
                deadLetterQueueUrl = TEST_JOB_CONFIG.deadLetterQueueUrl
            }
        val consumer = consumerFactory.get(config, jobHandler.asProvider())
        jobPublisher.publish(TestJob())
        // advance the clock some arbitrary amount less than the max age
        clock.advance(10, TimeUnit.MINUTES)
        val messages = consumer.receiveMessages()
        val jobResult = consumer.handleMessage(messages.single(), clock.createStopwatch())
        assertThat(jobResult.state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `job skipped when age exceeds configured max age`() {
        jobHandler.handleBodies.add {
            throw Exception("Should not be handled")
        }
        val maxAgeHours = 1L
        val config = TEST_JOB_CONFIG.copy(discardPolicy = DiscardIfTooOld(org.joda.time.Duration.standardHours(maxAgeHours)))
            .apply {
                queueUrl = TEST_JOB_CONFIG.queueUrl
                deadLetterQueueUrl = TEST_JOB_CONFIG.deadLetterQueueUrl
            }
        val consumer = consumerFactory.get(config, jobHandler.asProvider())
        jobPublisher.publish(TestJob())
        clock.advance(maxAgeHours + 1, TimeUnit.HOURS)
        val messages = consumer.receiveMessages()
        val jobResult = consumer.handleMessage(messages.single(), clock.createStopwatch())
        with(jobResult) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("message is too old")
        }

        assertThat(inMemoryJobs.pendingMessagesForQueue(config.queueUrl!!))
            .withFailMessage("Expected queue ${config.queueUrl!!} to have messages deleted after it is too old")
            .isEmpty()

        assertThatMetric(DiscardedJobMetric).withLabels(
            DiscardedJobMetric.Labels.DISCARD_POLICY withValue DiscardIfTooOld::class,
            DiscardedJobMetric.Labels.QUEUE withValue TEST_JOB_CONFIG.queueName,
        ).hasCountOf(1)
    }

    @Test
    fun `job retried on retry exception`() {
        val message = "RETRYING VIA EXCEPTION"
        jobHandler.handleBodies.add {
            throw Exception(message) // any other exception will cause a retry
        }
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
                MessageHandlerHitsMetric.Labels.ERROR withValue true,
                MessageHandlerHitsMetric.Labels.ERROR_TYPE withValue ErrorTypeLabel.ERROR,
                MessageHandlerHitsMetric.Labels.JOB_STATE withValue RunState.RETRY,
                MessageHandlerHitsMetric.Labels.QUEUE_PRIORITY withValue TEST_JOB_CONFIG.priority,
            ).hasCountOf(1)
    }

    @Test
    fun `job retried on transient exception sets transient error type metric label`() {
        val message = "RETRYING VIA TRANSIENT EXCEPTION"
        jobHandler.handleBodies.add {
            throw SQLTransientConnectionException(message)
        }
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
                MessageHandlerHitsMetric.Labels.ERROR withValue true,
                MessageHandlerHitsMetric.Labels.ERROR_TYPE withValue ErrorTypeLabel.TRANSIENT,
                MessageHandlerHitsMetric.Labels.JOB_STATE withValue RunState.RETRY,
                MessageHandlerHitsMetric.Labels.QUEUE_PRIORITY withValue TEST_JOB_CONFIG.priority,
            ).hasCountOf(1)
    }

    @Test
    fun `failed handle`() {
        randoms.enqueueNextLongValues(0)

        jobPublisher.publish(TestJob(status = JobRun.retry()))
        clock.advance(1L)
        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)
        consumer.handleMessage(messages.single(), clock.createStopwatch())

        val spans = tracer.finishedSpans()
        assertThat(spans).hasSize(2)

        val span = spans[1]
        assertThat(span.operationName()).isEqualTo(OPT_MESSAGE_HANDLER)
        assertThat(span.tags()["error"] as Boolean).isTrue()

        // Ownership is assigned.
        assertThat(span.tags()).containsAllEntriesOf(ProductAreaTagProvider.of(ProductArea.JOBS).tags)

        // The job is retried in 2 seconds, so this only waits 2 seconds in practice.
        clock.advance(2_000L)

        assertThat(consumer.receiveMessages()).hasSize(1)
    }

    @Test
    fun `job is cancelled by user`() {
        randoms.enqueueNextLongValues(0)

        jobPublisher.publish(TestJob(status = JobRun.retry()))
        val messages = consumer.receiveMessages()

        val message = messages.single()

        settingsMutator.writeSingleValue(JobSettings.DISABLED_JOB_IDS, listOf(message.messageId()))

        consumer.handleMessage(message, clock.createStopwatch())
        assertThat(TestErrorAppender.removeEntriesContaining { it.throwable is JobCancelledException }).isTrue()

        assertThat(jobHandler.handles).isEqualTo(0)

        assertThat(inMemoryJobs.pendingMessagesForQueue(queueUrl)).isEmpty()
    }

    @Test
    fun `backoff delay`() {
        // Our exponential (power of two) at base by attempt.
        // [5, 10, 20, 40, 80, 160, 320, 640]

        // Exponential backoff with 50% jitter (real random with range)
        assertThat(consumer.retryBackoff(1)).isBetween(2, 5)
        assertThat(consumer.retryBackoff(2)).isBetween(5, 10)
        assertThat(consumer.retryBackoff(3)).isBetween(10, 20)
        assertThat(consumer.retryBackoff(4)).isBetween(20, 40)

        // Fixed "random" values for jitter.
        randoms.enqueueNextLongValues(2100, 3057, 7500, 1982) // millis
        assertThat(consumer.retryBackoff(1)).isEqualTo(4) // 5
        assertThat(consumer.retryBackoff(2)).isEqualTo(8) // 10
        assertThat(consumer.retryBackoff(3)).isEqualTo(17) // 20(handler, j
        assertThat(consumer.retryBackoff(4)).isEqualTo(21) // 40

        // Maximum delay.
        assertThat(consumer.retryBackoff(11)).isBetween(1800, 3600)
        assertThat(consumer.retryBackoff(100)).isBetween(1800, 3600)

        // Invalid attempts are counted as first attempt.
        assertThat(consumer.retryBackoff(-1)).isBetween(2, 5)
        assertThat(consumer.retryBackoff(-10)).isBetween(2, 5)
    }

    @Test
    fun `failed publish throws exception`() {
        inMemorySqsClient.failNextSend = true
        assertThatThrownBy {
            jobPublisher.publish(TestJob())
        }.isNotNull()
        assertThat(consumer.receiveMessages()).isEmpty()
    }
}
