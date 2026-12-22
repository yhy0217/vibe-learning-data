package com.faire.core.event

import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.test.FaireTestRule
import com.google.gson.Gson
import jakarta.inject.Inject
import org.apache.commons.codec.digest.DigestUtils
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val TEST_STREAM = "test-stream"
private const val EXISTING_ROOT_OPERATION_ID = "existing-rop"
private const val EXISTING_ROOT_OPERATION_TYPE = "existing-ropt"
private const val WRAPPER_ROOT_OPERATION_ID = "wrapper-rop"
private const val WRAPPER_ROOT_OPERATION_TYPE = "wrapper-ropt"
private const val HEADER_ROOT_OPERATION_ID = "hdr-rop"
private const val HEADER_ROOT_OPERATION_TYPE = "hdr-ropt"

@TagProductArea(ProductArea.EVENTS)
internal class SqsEventRetryStrategyTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            BaseGsonTypeAdapterModule(),
            TestJobPublisherModule(),
            object : KAbstractModule() {
                override fun configure() {
                    // Needed for TestJobPublisherModule
                    bind<Transactor>().toInstance(FakeTransactor)
                }
            },
        )
        .build()

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var clock: Clock

    @Before
    fun setup() {
        jobPublisher.runJobs(shouldRunJobs = false) // Don't auto-run jobs, just track them
    }

    @Test
    fun `publishes retry job for failed event consumption`() {
        val streamName = StreamName(TEST_STREAM)
        val (retryHandler, _) = createRetryStrategy(streamName)
        val eventWrapper = createEventWrapper(
            rootOperationId = WRAPPER_ROOT_OPERATION_ID,
            rootOperationType = WRAPPER_ROOT_OPERATION_TYPE,
        )

        retryHandler.retryForConsumptionFailure(eventWrapper, "TestConsumer")

        // Verify that a retry job was published
        val publishedJobs = jobPublisher.publishedJobs(EventRetryJob::class.java)
        assertThat(publishedJobs).hasSize(1)

        val retryJob = publishedJobs.first()
        assertThat(retryJob.streamName).isEqualTo(streamName)
        assertThat(retryJob.consumerName).isEqualTo("TestConsumer")
        assertThat(retryJob.eventWrapperBase64).isNotBlank()
    }

    @Test
    fun `publishes retry job for failed event deserialization`() {
        val streamName = StreamName(TEST_STREAM)
        val (retryHandler, _) = createRetryStrategy(streamName)

        val eventWrapperBase64 = "dGVzdC1kYXRh" // base64 encoded "test-data"
        val headers = mapOf("event-wrapper-version" to "v1".toByteArray())

        retryHandler.retryForDeserializationFailure(
            eventWrapperBase64 = eventWrapperBase64,
            headers = headers,
        )

        // Verify that a retry job was published
        val publishedJobs = jobPublisher.publishedJobs(EventRetryJob::class.java)
        assertThat(publishedJobs).hasSize(1)

        val retryJob = publishedJobs.first()
        assertThat(retryJob.streamName).isEqualTo(streamName)
        assertThat(retryJob.consumerName).isNull()
        assertThat(retryJob.eventWrapperBase64).isEqualTo(eventWrapperBase64)
        assertThat(retryJob.headers).containsOnlyKeys("event-wrapper-version")
        assertThat(String(retryJob.headers.getValue("event-wrapper-version"))).isEqualTo("v1")
    }

    @Test
    fun `retryForConsumptionFailure propagates root operation values from event wrapper`() {
        val (retryHandler, capturingJobPublisher) = createRetryStrategy()
        val eventWrapper = createEventWrapper(
            rootOperationId = WRAPPER_ROOT_OPERATION_ID,
            rootOperationType = WRAPPER_ROOT_OPERATION_TYPE,
        )

        LoggingMdc.withLoggingContext(
            map = mapOf(
                LoggingMdc.ROOT_OPERATION_ID_KEY to EXISTING_ROOT_OPERATION_ID,
                LoggingMdc.ROOT_OPERATION_TYPE_KEY to EXISTING_ROOT_OPERATION_TYPE,
            ),
            restorePrevious = true,
        ) {
            retryHandler.retryForConsumptionFailure(eventWrapper, "TestConsumer")

            with(capturingJobPublisher.lastPublishLoggingContext()) {
                assertThat(rootOperationId).isEqualTo(WRAPPER_ROOT_OPERATION_ID)
                assertThat(rootOperationType).isEqualTo(WRAPPER_ROOT_OPERATION_TYPE)
            }
            assertThat(LoggingMdc.rootOperationId()).isEqualTo(EXISTING_ROOT_OPERATION_ID)
            assertThat(LoggingMdc.rootOperationType()).isEqualTo(EXISTING_ROOT_OPERATION_TYPE)
        }
    }

    @Test
    fun `retryForDeserializationFailure propagates root operation values from headers`() {
        val (retryHandler, capturingJobPublisher) = createRetryStrategy()
        val eventWrapperBase64 = "dGVzdC1kYXRh"
        val headers = mapOf(
            HEADER_ROOT_OPERATION_NAME to HEADER_ROOT_OPERATION_ID.toByteArray(),
            HEADER_ROOT_OPERATION_TYPE_NAME to HEADER_ROOT_OPERATION_TYPE.toByteArray(),
        )

        LoggingMdc.withLoggingContext(
            map = mapOf(
                LoggingMdc.ROOT_OPERATION_ID_KEY to EXISTING_ROOT_OPERATION_ID,
                LoggingMdc.ROOT_OPERATION_TYPE_KEY to EXISTING_ROOT_OPERATION_TYPE,
            ),
            restorePrevious = true,
        ) {
            retryHandler.retryForDeserializationFailure(eventWrapperBase64, headers)

            with(capturingJobPublisher.lastPublishLoggingContext()) {
                assertThat(rootOperationId).isEqualTo(HEADER_ROOT_OPERATION_ID)
                assertThat(rootOperationType).isEqualTo(HEADER_ROOT_OPERATION_TYPE)
            }
            assertThat(LoggingMdc.rootOperationId()).isEqualTo(EXISTING_ROOT_OPERATION_ID)
            assertThat(LoggingMdc.rootOperationType()).isEqualTo(EXISTING_ROOT_OPERATION_TYPE)
        }
    }

    @Test
    fun `retryForConsumptionFailure clears both root operation keys when event wrapper root operation pair is incomplete`() {
        val (retryHandler, capturingJobPublisher) = createRetryStrategy()
        val eventWrapper = createEventWrapper(
            rootOperationId = WRAPPER_ROOT_OPERATION_ID,
            rootOperationType = null,
        )

        LoggingMdc.withLoggingContext(
            map = mapOf(
                LoggingMdc.ROOT_OPERATION_ID_KEY to EXISTING_ROOT_OPERATION_ID,
                LoggingMdc.ROOT_OPERATION_TYPE_KEY to EXISTING_ROOT_OPERATION_TYPE,
            ),
            restorePrevious = true,
        ) {
            retryHandler.retryForConsumptionFailure(eventWrapper, "TestConsumer")

            with(capturingJobPublisher.lastPublishLoggingContext()) {
                assertThat(rootOperationId).isNull()
                assertThat(rootOperationType).isNull()
            }
            assertThat(LoggingMdc.rootOperationId()).isEqualTo(EXISTING_ROOT_OPERATION_ID)
            assertThat(LoggingMdc.rootOperationType()).isEqualTo(EXISTING_ROOT_OPERATION_TYPE)
        }
    }

    @Test
    fun `retryForDeserializationFailure clears both root operation keys when header root operation pair is incomplete`() {
        val (retryHandler, capturingJobPublisher) = createRetryStrategy()
        val eventWrapperBase64 = "dGVzdC1kYXRh"
        val headers = mapOf(HEADER_ROOT_OPERATION_NAME to HEADER_ROOT_OPERATION_ID.toByteArray())

        LoggingMdc.withLoggingContext(
            map = mapOf(
                LoggingMdc.ROOT_OPERATION_ID_KEY to EXISTING_ROOT_OPERATION_ID,
                LoggingMdc.ROOT_OPERATION_TYPE_KEY to EXISTING_ROOT_OPERATION_TYPE,
            ),
            restorePrevious = true,
        ) {
            retryHandler.retryForDeserializationFailure(eventWrapperBase64, headers)

            with(capturingJobPublisher.lastPublishLoggingContext()) {
                assertThat(rootOperationId).isNull()
                assertThat(rootOperationType).isNull()
            }
            assertThat(LoggingMdc.rootOperationId()).isEqualTo(EXISTING_ROOT_OPERATION_ID)
            assertThat(LoggingMdc.rootOperationType()).isEqualTo(EXISTING_ROOT_OPERATION_TYPE)
        }
    }

    @Test
    fun `retryForConsumptionFailure does not set root operation when event wrapper root operation is null`() {
        val (retryHandler, capturingJobPublisher) = createRetryStrategy()
        val eventWrapper = createEventWrapper(
            rootOperationId = null,
            rootOperationType = null,
        )

        LoggingMdc.clear()
        try {
            retryHandler.retryForConsumptionFailure(eventWrapper, "TestConsumer")
        } finally {
            LoggingMdc.clear()
        }

        with(capturingJobPublisher.lastPublishLoggingContext()) {
            assertThat(rootOperationId).isNull()
            assertThat(rootOperationType).isNull()
        }
    }

    private fun createRetryStrategy(streamName: StreamName = StreamName(TEST_STREAM)): Pair<SqsEventRetryStrategy, CapturingJobPublisher> {
        val capturingJobPublisher = CapturingJobPublisher(jobPublisher)
        return SqsEventRetryStrategy(capturingJobPublisher, gson, streamName) to capturingJobPublisher
    }

    private fun createEventWrapper(
        rootOperationId: String?,
        rootOperationType: String?,
    ): EventWrapper<TestEvent> {
        val now = clock.currentDateTime()
        return EventWrapper(
            event = TestEvent("test-data"),
            published_at = now,
            dispatched_at = now,
            root_operation_id = rootOperationId,
            root_operation_type = rootOperationType,
            publisher = "test-service",
            publisher_region = "us-west-2",
        )
    }

    @EventStreamName(TEST_STREAM)
    private data class TestEvent(val data: String) : Event {
        override fun shardingKey(): String {
            return DigestUtils.sha1Hex(data)
        }
    }
}

private const val HEADER_ROOT_OPERATION_NAME = "root_operation_id"
private const val HEADER_ROOT_OPERATION_TYPE_NAME = "root_operation_type"

private data class PublishLoggingContext(
    val rootOperationId: String?,
    val rootOperationType: String?,
)

private class CapturingJobPublisher(
    private val delegate: JobPublisher,
) : JobPublisher by delegate {
    private val publishLoggingContexts = mutableListOf<PublishLoggingContext>()

    override fun <J : MqJob> publish(job: J) {
        publishLoggingContexts += PublishLoggingContext(
            rootOperationId = LoggingMdc.rootOperationId(),
            rootOperationType = LoggingMdc.rootOperationType(),
        )
        delegate.publish(job)
    }

    fun lastPublishLoggingContext(): PublishLoggingContext {
        return publishLoggingContexts.last()
    }
}
