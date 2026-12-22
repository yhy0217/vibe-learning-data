package com.faire.core.event

import com.faire.core.event.TestEventConsumer.Companion.TEST_EVENT_STREAM
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.Clock
import com.faire.persistence.FairePersistenceTestRule
import com.faire.test.FaireTestRule
import com.google.gson.Gson
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import java.util.Base64

@TagProductArea(ProductArea.EVENTS)
internal class KinesisEventRetryJobHandlerTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            EventEmptyMapBindingsModule,
            SingleEventConsumerModule.create<AllRegionsEventConsumer>(
                multiRegionStrategy = MultiRegionStrategy.CONSUME_IN_ALL_REGIONS,
            ),
            object : KAbstractModule() {
                override fun configure() {
                    bind<EventRetryExecutor>().to<RealEventRetryExecutor>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var handler: KinesisEventRetryJobHandler

    @Inject
    private lateinit var consumer: AllRegionsEventConsumer

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var clock: Clock

    @Test
    fun `will skip job run if no registered consumer`() {
        val job = EventRetryJob(
            streamName = StreamName("unregistered-stream"),
            eventWrapperBase64 = "",
            consumerName = null,
            headers = mapOf(),
        )
        val jobRun = handler.handle(job)
        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
    }

    @Test
    fun `will retry on all consumers of the stream if the specified consumer cannot be found`() {
        consumer.clear()
        val job = retryJobFor(consumerName = "unregistered-consumer")

        val jobRun = handler.handle(job)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(consumer.consumedSingleEvents.single()).isEqualTo(TestEvent("event"))
        assertThat(
            TestErrorAppender.removeLastMessageContaining(
                "Couldn't find the consumer with name unregistered-consumer for stream test-event, " +
                    "retrying all consumers for stream test-event",
            ),
        ).isNotNull()
    }

    @Test
    fun `will retry only the consumer persisted under a previous package`() {
        consumer.clear()
        val job = retryJobFor(consumerName = "com.faire.legacy.AllRegionsEventConsumer")

        val jobRun = handler.handle(job)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(consumer.consumedSingleEvents.single()).isEqualTo(TestEvent("event"))
    }

    @Test
    fun `dead letter tags use the product area of a consumer persisted under a previous package`() {
        val job = retryJobFor(consumerName = "com.faire.legacy.AllRegionsEventConsumer")

        val tags = handler.onDeadLettered(
            job = job,
            jobRun = JobRun.retry("failed"),
            defaultMetricTags = JobHandler.DeadLetterMetricTags(
                productArea = ProductArea.EVENTS,
                jobPriority = JobPriority.NORMAL,
            ),
        )

        assertThat(tags.productArea).isEqualTo(ProductArea.TEST)
        assertThat(
            TestErrorAppender.removeLastMessageContaining("All Kinesis event retries failed"),
        ).isNotNull()
    }

    private fun retryJobFor(consumerName: String): EventRetryJob {
        val wrapper = EventWrapper(
            event = TestEvent("event"),
            published_at = clock.currentDateTime(),
            dispatched_at = null,
            root_operation_id = null,
            root_operation_type = null,
            publisher = null,
            publisher_region = null,
        )
        return EventRetryJob(
            streamName = StreamName(TEST_EVENT_STREAM),
            eventWrapperBase64 = Base64.getEncoder().encodeToString(gson.toJson(wrapper).toByteArray()),
            consumerName = consumerName,
            headers = mapOf("x-test" to "value".toByteArray()),
        )
    }
}
