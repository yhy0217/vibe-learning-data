package com.faire.misk.event

import com.faire.address.Country
import com.faire.core.event.BatchEventConsumer
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.Event
import com.faire.core.event.EventStreamName
import com.faire.core.event.PostEventsRequest
import com.faire.core.event.SingleEventConsumer
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.TestMiskCoreModule
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.EVENTS)
internal class EventBackfillActionTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())
            install(SingleEventConsumerModule.create<TestEventConsumer>())
            install(BatchEventConsumerModule.create<TestBatchEventConsumer>())
        }
    }

    @Inject
    private lateinit var eventBackfillAction: EventBackfillAction

    @Inject
    private lateinit var eventConsumer: TestEventConsumer

    @Inject
    private lateinit var batchEventConsumer: TestBatchEventConsumer

    @Test
    fun `backfilled events are consumed`() {
        val response = eventBackfillAction.PostEvents(postEventsRequest(excludedConsumerNames = listOf()))

        assertThat(response.excludedConsumerNamesApplied).isNull()
        assertThat(eventConsumer.consumedEvents).containsExactly(TEST_EVENT)
        assertThat(batchEventConsumer.consumedEvents).containsExactly(TEST_EVENT)
    }

    @Test
    fun `backfilled events are not consumed by the excluded consumers`() {
        val response = eventBackfillAction.PostEvents(
            postEventsRequest(excludedConsumerNames = listOf("TestEventConsumer")),
        )

        assertThat(response.excludedConsumerNamesApplied).isTrue()
        assertThat(eventConsumer.consumedEvents).isEmpty()
        assertThat(batchEventConsumer.consumedEvents).containsExactly(TEST_EVENT)
    }

    private fun postEventsRequest(excludedConsumerNames: List<String>): PostEventsRequest = PostEventsRequest(
        eventStreamName = "test-publishable-entities",
        events = listOf(
            """{"event":{"name":"foo","active":true,"country":"CAN"},"published_at":"2016-01-01T00:00:00.000Z"}""",
        ),
        excludedConsumerNames = excludedConsumerNames,
    )
}

private val TEST_EVENT = TestPublishableEntityEvent(
    name = "foo",
    active = true,
    country = Country.CAN,
)

@EventStreamName("test-publishable-entities")
internal data class TestPublishableEntityEvent(
    val name: String,
    val active: Boolean,
    val country: Country,
) : Event {
    override fun shardingKey(): String = name
}

@Singleton
@TagProductArea(ProductArea.TEST)
internal class TestEventConsumer @Inject constructor() : SingleEventConsumer<TestPublishableEntityEvent> {
    val consumedEvents = mutableListOf<TestPublishableEntityEvent>()

    override fun consume(event: TestPublishableEntityEvent) {
        consumedEvents += event
    }
}

@Singleton
@TagProductArea(ProductArea.TEST)
internal class TestBatchEventConsumer @Inject constructor() : BatchEventConsumer<TestPublishableEntityEvent> {
    val consumedEvents = mutableListOf<TestPublishableEntityEvent>()

    override fun consumeBatch(events: List<TestPublishableEntityEvent>) {
        consumedEvents += events
    }
}
