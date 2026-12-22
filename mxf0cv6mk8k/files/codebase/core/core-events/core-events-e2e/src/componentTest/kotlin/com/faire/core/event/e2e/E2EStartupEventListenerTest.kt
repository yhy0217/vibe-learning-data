package com.faire.core.event.e2e

import com.faire.core.env.AwsRegion
import com.faire.core.env.ServiceName
import com.faire.core.event.BatchEventConsumer
import com.faire.core.event.BatchEventConsumerModule
import com.faire.core.event.Event
import com.faire.core.event.EventStreamName
import com.faire.core.event.SingleEventConsumer
import com.faire.core.event.SingleEventConsumerModule
import com.faire.core.event.TestEventsModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import com.google.gson.Gson
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

private const val TEST_FILE_PATH = "e2e_events.json"

@TagProductArea(ProductArea.E2E)
@DisableInjectorCache
internal class E2EStartupEventListenerTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            TestEventsModule(),
            object : KAbstractModule() {
                override fun configure() {
                    bind<Transactor>().toInstance(FakeTransactor)

                    install(SingleEventConsumerModule.create<TestEventSingleConsumer>())
                    install(BatchEventConsumerModule.create<TestEventBatchConsumer>())
                }
            },
        )
        .build()

    @get:Rule
    val temporaryFolder: TemporaryFolder = TemporaryFolder()

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var awsRegion: AwsRegion

    @Inject
    private lateinit var eventSingleConsumer: TestEventSingleConsumer

    @Inject
    private lateinit var eventBatchConsumer: TestEventBatchConsumer

    @Inject
    private lateinit var e2eStartupEventListener: E2EStartupEventListener

    private lateinit var jsonFile: File

    private lateinit var e2eEventRecorder: E2EEventRecorder

    @Before
    fun setup() {
        // use the test file path
        jsonFile = temporaryFolder.newFile(TEST_FILE_PATH)

        e2eStartupEventListener.setFilePath(jsonFile.path)

        e2eEventRecorder = E2EEventRecorder(gson, jsonFile, ServiceName("test"), awsRegion)

        repeat(2) {
            e2eEventRecorder.record(TestE2EEvent("test-event"))
        }
    }

    @After
    fun teardown() {
        jsonFile.delete()
    }

    @Test
    fun `event listener processes the recorded events file correctly`() {
        e2eStartupEventListener.startService()
        assertThat(eventSingleConsumer.consumed).isEqualTo(2)
        assertThat(eventBatchConsumer.consumed).isEqualTo(2)
    }

    @Test
    fun `event listener skips the events with unknown event types`() {
        // add an unknown event
        val unknownEvent = UnknownEvent(name = "test")
        e2eEventRecorder.record(unknownEvent)

        e2eStartupEventListener.startService()
        assertThat(eventSingleConsumer.consumed).isEqualTo(2)
        assertThat(eventBatchConsumer.consumed).isEqualTo(2)
    }

    @EventStreamName("some-test-event-stream")
    private data class UnknownEvent(
        private val name: String,
    ) : Event {
        override fun shardingKey(): String {
            return name
        }
    }

    @TagProductArea(ProductArea.TEST)
    @Singleton
    private class TestEventSingleConsumer @Inject constructor() : SingleEventConsumer<TestE2EEvent> {
        var consumed: Int = 0

        override fun consume(event: TestE2EEvent) {
            consumed++
        }
    }

    @TagProductArea(ProductArea.TEST)
    @Singleton
    private class TestEventBatchConsumer @Inject constructor() : BatchEventConsumer<TestE2EEvent> {
        var consumed: Int = 0

        override fun consumeBatch(events: List<TestE2EEvent>) {
            consumed += events.size
        }
    }
}
