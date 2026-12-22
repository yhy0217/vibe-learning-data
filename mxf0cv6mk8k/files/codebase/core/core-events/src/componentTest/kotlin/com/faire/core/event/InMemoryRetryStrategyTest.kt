package com.faire.core.event

import com.faire.common.TestRandoms
import com.faire.common.TestRandomsModule
import com.faire.core.env.ConfigVars
import com.faire.core.env.Env
import com.faire.core.executors.FakeFaireExecutors
import com.faire.core.executors.FakeScheduledExecutorService
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.apache.commons.codec.digest.DigestUtils
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.time.Duration

private const val TEST_STREAM = "test-stream"

@TagProductArea(ProductArea.EVENTS)
internal class InMemoryRetryStrategyTest {

    private val fakeEventRetryExecutor = FakeEventRetryExecutor()

    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            TestRandomsModule(),
        )
        .extraModules(
            object : KAbstractModule() {
                override fun configure() {
                    bind<Transactor>().toInstance(FakeTransactor)
                    bind<EventRetryExecutor>().toInstance(fakeEventRetryExecutor)
                }
            },
        )
        .build()

    @Inject
    private lateinit var configVars: ConfigVars

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var scheduledExecutorService: FakeScheduledExecutorService

    @Inject
    private lateinit var randoms: TestRandoms

    @Inject
    private lateinit var env: Env

    private lateinit var fakeFaireExecutors: FakeFaireExecutors
    private lateinit var retryStrategyFactory: InMemoryRetryStrategy.Factory
    private lateinit var retryStrategy: InMemoryRetryStrategy
    private lateinit var testConsumer: TestConsumer

    private val initialDelay = Duration.ofSeconds(1)
    private val backoffMultiplier = 2.0

    @Before
    fun setup() {
        clock.resetClock()
        fakeEventRetryExecutor.consumerCalls.clear()
        randoms.reset()
        randoms.setNextDoubleResult(0.0) // Zero jitter for deterministic timing

        // Set up reasonable default config values
        configVars.overrideConfigValue(EventConfigKey.IN_MEMORY_EVENT_RETRY_MAX_ATTEMPTS, "3")
        configVars.overrideConfigValue(
            EventConfigKey.IN_MEMORY_EVENT_RETRY_INITIAL_DELAY_SECONDS,
            initialDelay.toSeconds().toString(),
        )
        configVars.overrideConfigValue(EventConfigKey.IN_MEMORY_EVENT_RETRY_BACKOFF_MULTIPLIER, backoffMultiplier.toString())

        testConsumer = TestConsumer("TestConsumer", shouldFail = true)
        fakeEventRetryExecutor.registerConsumer(StreamName(TEST_STREAM), "TestConsumer", testConsumer)

        fakeFaireExecutors = FakeFaireExecutors(env, scheduledExecutorService)
        retryStrategyFactory = InMemoryRetryStrategy.Factory(
            faireExecutors = fakeFaireExecutors,
            eventRetryExecutor = fakeEventRetryExecutor,
            randoms = randoms,
            configVars = configVars,
        )

        retryStrategy = retryStrategyFactory.create(
            StreamName(TEST_STREAM),
            "$TEST_STREAM-test",
        ) as InMemoryRetryStrategy
    }

    @Test
    fun `retryForDeserializationFailure drops event`() {
        val eventWrapperBase64 = "dGVzdC1kYXRh" // base64 encoded "test-data"

        retryStrategy.retryForDeserializationFailure(eventWrapperBase64)

        // Verify no consumers were called
        assertThat(fakeEventRetryExecutor.consumerCalls).isEmpty()
    }

    @Test
    fun `retryForConsumptionFailure schedules retry with correct delay`() {
        val eventWrapper = createTestEventWrapper()
        val consumerName = "TestConsumer"

        randoms.enqueueNextDoubleValues(0.0) // No jitter for deterministic timing

        retryStrategy.retryForConsumptionFailure(eventWrapper, consumerName)

        // Verify retry was not executed yet
        assertThat(fakeEventRetryExecutor.consumerCalls).isEmpty()

        // Advance clock by exactly the initial delay
        clock.advance(initialDelay)
        scheduledExecutorService.tick()

        assertThat(testConsumer.callCount).isEqualTo(1)
        assertThat(fakeEventRetryExecutor.consumerCalls).hasSize(1)
        assertThat(fakeEventRetryExecutor.consumerCalls[0].consumerName).isEqualTo(consumerName)
    }

    @Test
    fun `retryForConsumptionFailure retries multiple times with exponential backoff`() {
        val eventWrapper = createTestEventWrapper()
        val consumerName = "TestConsumer"

        randoms.enqueueNextDoubleValues(0.0, 0.0, 0.0) // No jitter for deterministic timing - 3 retry attempts

        retryStrategy.retryForConsumptionFailure(eventWrapper, consumerName)

        // Execute first retry (attempt 1) - initial delay
        clock.advance(initialDelay)
        scheduledExecutorService.tick()
        assertThat(testConsumer.callCount).isEqualTo(1)

        // Execute second retry (attempt 2) - initial delay * backoff multiplier
        val secondDelay = Duration.ofMillis((initialDelay.toMillis() * backoffMultiplier).toLong())
        clock.advance(secondDelay)
        scheduledExecutorService.tick()
        assertThat(testConsumer.callCount).isEqualTo(2)

        // Execute third retry (attempt 3) - previous delay * backoff multiplier
        val thirdDelay = Duration.ofMillis((secondDelay.toMillis() * backoffMultiplier).toLong())
        clock.advance(thirdDelay)
        scheduledExecutorService.tick()
        assertThat(testConsumer.callCount).isEqualTo(3)

        // No more retries after max attempts (3) reached
        val fourthDelay = Duration.ofMillis((thirdDelay.toMillis() * backoffMultiplier).toLong())
        clock.advance(fourthDelay)
        scheduledExecutorService.tick()
        assertThat(testConsumer.callCount).isEqualTo(3)
    }

    @Test
    fun `retryForConsumptionFailure stops retrying after success`() {
        // Set up consumer that succeeds
        val succeedingConsumer = TestConsumer("SucceedingConsumer", shouldFail = false)
        fakeEventRetryExecutor.registerConsumer(StreamName(TEST_STREAM), "SucceedingConsumer", succeedingConsumer)

        val eventWrapper = createTestEventWrapper()
        val consumerName = "SucceedingConsumer"

        randoms.enqueueNextDoubleValues(0.0) // No jitter for deterministic timing

        retryStrategy.retryForConsumptionFailure(eventWrapper, consumerName)

        // Execute retry
        clock.advance(initialDelay)
        scheduledExecutorService.tick()

        // Consumer should have been called once and succeeded
        assertThat(succeedingConsumer.callCount).isEqualTo(1)

        // Verify no further retries happen even after more time passes
        clock.advance(initialDelay.multipliedBy(backoffMultiplier.toLong()))
        scheduledExecutorService.tick()
        assertThat(succeedingConsumer.callCount).isEqualTo(1)
    }

    @Test
    fun `retry rejected when pending tasks at capacity`() {
        configVars.overrideConfigValue(EventConfigKey.IN_MEMORY_EVENT_RETRY_MAX_PENDING_TASKS, "0")

        // Recreate strategy with new config
        retryStrategy = retryStrategyFactory.create(
            StreamName(TEST_STREAM),
            "$TEST_STREAM-test",
        ) as InMemoryRetryStrategy

        val eventWrapper = createTestEventWrapper()
        val consumerName = "TestConsumer"

        retryStrategy.retryForConsumptionFailure(eventWrapper, consumerName)

        // Verify no retry was executed due to capacity limit
        clock.advance(initialDelay.multipliedBy(10))
        scheduledExecutorService.tick()
        assertThat(fakeEventRetryExecutor.consumerCalls).isEmpty()

        // Consume the expected error message to prevent test framework complaints
        TestErrorAppender.takeLastMessageContaining("Max pending retry tasks reached")
    }

    private fun createTestEventWrapper(): EventWrapper<TestEvent> {
        val event = TestEvent("test-data")
        return EventWrapper(
            event = event,
            published_at = clock.currentDateTime(),
            dispatched_at = clock.currentDateTime(),
            root_operation_id = "test-operation",
            root_operation_type = "test-type",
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
