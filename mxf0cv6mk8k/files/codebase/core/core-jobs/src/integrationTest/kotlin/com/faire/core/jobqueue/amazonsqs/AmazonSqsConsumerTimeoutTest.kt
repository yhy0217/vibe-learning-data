package com.faire.core.jobqueue.amazonsqs

import com.faire.core.executors.FakeScheduledExecutorService
import com.faire.core.jobqueue.ForSqsConsumerDispatch
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.jobqueue.amazonsqs.TestJob.Companion.TEST_JOB_CONFIG
import com.faire.core.jobqueue.asProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.FairePersistenceTestRule
import com.faire.settings.JobSettings
import com.faire.settings.SettingsMutator
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

private const val INTERRUPT_AWAIT_TIMEOUT_SECONDS = 10L

@TagProductArea(ProductArea.JOBS)
internal class AmazonSqsConsumerTimeoutTest {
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
    private lateinit var amazonSqsInitializer: AmazonSqsInitializer

    @Inject
    private lateinit var jobPublisher: JobPublisher

    @Inject
    private lateinit var inMemoryJobs: InMemoryJobs

    @Inject
    private lateinit var clock: TestClock

    @Inject
    @ForSqsConsumerDispatch
    private lateinit var scheduledExecutorService: FakeScheduledExecutorService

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

    @Suppress("ThreadSleepShouldBeReplacedWithClock") // Intentional: Thread.sleep blocks worker thread until interrupted
    @Test
    fun `job times out and is marked for retry`() {
        // Set a short timeout (1 second)
        settingsMutator.writeSingleValue(JobSettings.JOB_EXECUTION_TIMEOUT_SECONDS, 1L)

        // Track if the job was interrupted
        val wasInterrupted = CountDownLatch(1)

        jobPublisher.publish(TestJob())
        jobHandler.handleBodies.add {
            try {
                // Sleep longer than the timeout - this blocks the worker thread
                // until Future.get(timeout) times out and interrupts it
                Thread.sleep(10000)
            } catch (_: InterruptedException) {
                wasInterrupted.countDown()
                Thread.currentThread().interrupt()
            }
        }

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)
        val stopwatch = clock.createStopwatch()

        // Run the message handler (this will timeout)
        val jobRun = consumer.handleMessage(messages.single(), stopwatch)

        // Verify the job was retried due to timeout
        assertThat(jobRun.state).isEqualTo(RunState.RETRY)
        assertThat(jobRun.message).contains("timed out")

        // Verify the thread was interrupted
        assertThat(wasInterrupted.await(INTERRUPT_AWAIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue()
    }

    @Test
    fun `job completes before timeout`() {
        // Set a longer timeout (60 seconds)
        settingsMutator.writeSingleValue(JobSettings.JOB_EXECUTION_TIMEOUT_SECONDS, 60L)

        jobPublisher.publish(TestJob())

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)

        val jobRun = consumer.handleMessage(messages.single(), clock.createStopwatch())

        // Verify the job completed successfully
        assertThat(jobRun.state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `timeout disabled with value 0`() {
        // Disable timeout with value 0
        settingsMutator.writeSingleValue(JobSettings.JOB_EXECUTION_TIMEOUT_SECONDS, 0L)

        jobPublisher.publish(TestJob())

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)

        val jobRun = consumer.handleMessage(messages.single(), clock.createStopwatch())

        // Verify the job completed successfully (no timeout)
        assertThat(jobRun.state).isEqualTo(RunState.DONE)
    }

    @Suppress("ThreadSleepShouldBeReplacedWithClock") // Intentional: Thread.sleep blocks worker thread until interrupted
    @Test
    fun `per-queue timeout override takes precedence over global timeout`() {
        // Set a long global timeout (60 seconds)
        settingsMutator.writeSingleValue(JobSettings.JOB_EXECUTION_TIMEOUT_SECONDS, 60L)

        // Set a short per-queue override for the test queue (1 second)
        settingsMutator.writeSingleValue(
            JobSettings.JOB_EXECUTION_TIMEOUT_SECONDS_FOR_QUEUE_OVERRIDE,
            mapOf("test" to 1L),
        )

        // Track if the job was interrupted
        val wasInterrupted = CountDownLatch(1)

        jobPublisher.publish(TestJob())
        jobHandler.handleBodies.add {
            try {
                // Sleep longer than the per-queue timeout but less than the global timeout - this blocks the worker thread
                // until Future.get(timeout) times out and interrupts it
                Thread.sleep(2000)
            } catch (_: InterruptedException) {
                wasInterrupted.countDown()
                Thread.currentThread().interrupt()
            }
        }

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)
        val stopwatch = clock.createStopwatch()

        // Run the message handler (this will timeout using the 1 second override, not the 60 second global)
        val jobRun = consumer.handleMessage(messages.single(), stopwatch)

        // Verify the job was retried due to timeout
        assertThat(jobRun.state).isEqualTo(RunState.RETRY)
        assertThat(jobRun.message).contains("timed out")

        // Verify the thread was interrupted
        assertThat(wasInterrupted.await(INTERRUPT_AWAIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)).isTrue()
    }

    @Test
    fun `lease extension stops after timeout`() {
        // Set timeout to 150 seconds (long enough for first lease extension at ~105s)
        // Lease extension initial delay = VISIBILITY_TIMEOUT_SECONDS(120) - VISIBILITY_TIMEOUT_BUFFER_SECONDS(15) = 105s
        settingsMutator.writeSingleValue(JobSettings.JOB_EXECUTION_TIMEOUT_SECONDS, 150L)

        // Capture job execution states to verify on main thread
        val initialPendingCount = AtomicReference<Int>()
        val pendingCountAfterFirstExtension = AtomicReference<Int>()
        val pendingCountAfterSecondTick = AtomicReference<Int>()

        jobPublisher.publish(TestJob())

        jobHandler.handleBodies.add {
            // Capture initial state: no pending messages (message is being processed)
            initialPendingCount.set(inMemoryJobs.pendingMessagesForQueue(queueUrl).size)

            // Advance clock to 110 seconds (past the ~105s initial delay, before the 150s timeout)
            clock.advance(110, TimeUnit.SECONDS)
            scheduledExecutorService.tick()

            // Capture state after first lease extension (message should be pending with future runAt)
            pendingCountAfterFirstExtension.set(inMemoryJobs.pendingMessagesForQueue(queueUrl).size)

            // Advance clock past the timeout threshold (total: 110 + 50 = 160s > 150s timeout)
            clock.advance(50, TimeUnit.SECONDS)

            // Tick again - this should NOT extend the lease since timeout passed
            scheduledExecutorService.tick()

            // Capture state after timeout - lease extension should have stopped
            // The message should still be at its previous visibility timeout (not extended again)
            pendingCountAfterSecondTick.set(inMemoryJobs.pendingMessagesForQueue(queueUrl).size)

            JobRun.done()
        }

        val messages = consumer.receiveMessages()
        assertThat(messages).hasSize(1)

        // Run the job handler
        consumer.handleMessage(messages.single(), clock.createStopwatch())

        // Verify captured states on the main thread
        assertThat(initialPendingCount.get()).isEqualTo(0)
        assertThat(pendingCountAfterFirstExtension.get()).isEqualTo(1)
        // After timeout, the lease extension should have stopped. The message is still
        // in the pending queue (not extended again), so it should still be 1.
        assertThat(pendingCountAfterSecondTick.get()).isEqualTo(1)
    }
}
