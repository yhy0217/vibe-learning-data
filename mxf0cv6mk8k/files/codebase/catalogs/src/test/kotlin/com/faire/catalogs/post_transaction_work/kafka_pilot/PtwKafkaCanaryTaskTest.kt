package com.faire.catalogs.post_transaction_work.kafka_pilot

import com.faire.api.isIllegalStateException
import com.faire.catalogs.post_transaction_work.PostTransactionWorkKey
import com.faire.catalogs.post_transaction_work.settings.CatalogsPostTransactionWorkSetting.CATALOGS_PTW_KAFKA_CANARY_CADENCE
import com.faire.catalogs.post_transaction_work.settings.CatalogsPostTransactionWorkSetting.CATALOGS_PTW_KAFKA_SHADOW_ENABLED
import com.faire.cluster.LeadershipProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.core.time.TestClock
import com.faire.persistence.TransactionRetryStrategy
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.settings.Settings
import com.faire.settings.types.DurationValue
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.COCKROACH_DB)
internal class PtwKafkaCanaryTaskTest {
    private val settings = mockk<Settings>()
    private val clock = TestClock()
    private val leadershipProvider = mockk<LeadershipProvider>()
    private val session = mockk<WriteSession>()
    private val transactor = mockk<Transactor>()
    private val canary = mockk<PtwKafkaCanaryPublisher>()
    private val task = PtwKafkaCanaryTask(settings, clock, leadershipProvider, transactor, canary)

    @BeforeEach
    fun setUp() {
        every { leadershipProvider.isLeader() } returns true
    }

    @Test
    fun `disabled shadow setting exits without opening a transaction`() {
        every { settings.get(CATALOGS_PTW_KAFKA_SHADOW_ENABLED) } returns false

        task.doWork()

        verify(exactly = 0) { transactor.callPrimary(any<TransactionRetryStrategy>(), any<(WriteSession) -> Any?>()) }
    }

    @Test
    fun `non-leader exits without opening a transaction`() {
        every { leadershipProvider.isLeader() } returns false
        every { settings.get(CATALOGS_PTW_KAFKA_SHADOW_ENABLED) } returns true

        task.doWork()

        verify(exactly = 0) { transactor.callPrimary(any<TransactionRetryStrategy>(), any<(WriteSession) -> Any?>()) }
    }

    @Test
    fun `stops mid-run without publishing again after losing leadership during sleep`() {
        var isLeader = true
        val leadershipChangingClock = object : Clock() {
            override fun nanoTime(): Long = clock.nanoTime()

            override fun currentTimeMillis(): Long = clock.currentTimeMillis()

            override fun sleepInterruptibly(milliseconds: Long, nanoseconds: Int) {
                clock.sleepInterruptibly(milliseconds, nanoseconds)
                isLeader = false
            }
        }
        val leadershipAwareTask = PtwKafkaCanaryTask(
            settings = settings,
            clock = leadershipChangingClock,
            leadershipProvider = leadershipProvider,
            transactor = transactor,
            canary = canary,
        )
        every { leadershipProvider.isLeader() } answers { isLeader }
        every { settings.get(CATALOGS_PTW_KAFKA_SHADOW_ENABLED) } returns true
        every { settings.get(CATALOGS_PTW_KAFKA_CANARY_CADENCE) } returns DurationValue.ofSeconds(5)
        stubDirectTransactor()
        val sequences = mutableListOf<Int>()
        every { canary.publish(session, any(), any()) } answers {
            sequences.add(thirdArg())
            canaryKey()
        }

        leadershipAwareTask.doWork()

        assertThat(sequences).containsExactly(1)
    }

    @Test
    fun `publishes multiple iterations across the two-minute run window at five-second cadence`() {
        every { settings.get(CATALOGS_PTW_KAFKA_SHADOW_ENABLED) } returns true
        every { settings.get(CATALOGS_PTW_KAFKA_CANARY_CADENCE) } returns DurationValue.ofSeconds(5)
        stubDirectTransactor()
        val publications = mutableListOf<Publication>()
        every { canary.publish(session, any(), any()) } answers {
            publications.add(Publication(clock.currentTimeMillis(), secondArg(), thirdArg()))
            canaryKey()
        }

        val startedAt = clock.currentTimeMillis()
        task.doWork()

        assertThat(publications).hasSize(24)
        assertThat(publications.map { it.runId }.distinct()).hasSize(1)
        assertThat(publications.map { it.sequence }).containsExactlyElementsOf((1..24).toList())
        assertThat(publications.map { it.publishedAtMillis - startedAt })
            .containsExactlyElementsOf((0 until 24).map { it * 5_000L })
    }

    @Test
    fun `enforces configured cadence across consecutive fixed-rate run boundaries`() {
        var enabled = true
        every { settings.get(CATALOGS_PTW_KAFKA_SHADOW_ENABLED) } answers { enabled }
        every { settings.get(CATALOGS_PTW_KAFKA_CANARY_CADENCE) } returns DurationValue.ofSeconds(5)
        stubDirectTransactor()
        val publications = mutableListOf<Publication>()
        var secondRunStarted = false
        every { canary.publish(session, any(), any()) } answers {
            val startedAt = clock.currentTimeMillis()
            clock.advance(200, TimeUnit.MILLISECONDS)
            publications.add(Publication(startedAt, secondArg(), thirdArg()))
            if (secondRunStarted) {
                enabled = false
            }
            canaryKey()
        }

        val firstRunStart = clock.currentTimeMillis()
        task.doWork()
        val firstRunCount = publications.size
        val lastFirstRunEnd = clock.currentTimeMillis()

        val nextScheduledStart = firstRunStart + TimeUnit.MINUTES.toMillis(2)
        if (clock.currentTimeMillis() < nextScheduledStart) {
            clock.advance(nextScheduledStart - clock.currentTimeMillis(), TimeUnit.MILLISECONDS)
        }
        secondRunStarted = true
        task.doWork()

        assertThat(publications).hasSize(firstRunCount + 1)
        val firstSecondRunPublish = publications[firstRunCount]
        assertThat(firstSecondRunPublish.publishedAtMillis - lastFirstRunEnd).isGreaterThanOrEqualTo(5_000L)
        assertThat(firstSecondRunPublish.sequence).isEqualTo(1)
    }

    @Test
    fun `continues publishing after backward clock adjustment`() {
        var enabled = true
        every { settings.get(CATALOGS_PTW_KAFKA_SHADOW_ENABLED) } answers { enabled }
        every { settings.get(CATALOGS_PTW_KAFKA_CANARY_CADENCE) } returns DurationValue.ofSeconds(5)
        stubDirectTransactor()
        val publications = mutableListOf<Publication>()
        every { canary.publish(session, any(), any()) } answers {
            publications.add(Publication(clock.currentTimeMillis(), secondArg(), thirdArg()))
            enabled = false
            canaryKey()
        }

        task.doWork()
        clock.recede(5, TimeUnit.MINUTES)
        enabled = true
        task.doWork()

        assertThat(publications).hasSize(2)
        assertThat(publications[1].runId).isNotEqualTo(publications[0].runId)
        assertThat(publications[1].sequence).isEqualTo(1)
    }

    @Test
    fun `applies updated cadence on subsequent iterations within a run`() {
        var enabled = true
        var cadence = DurationValue.ofSeconds(5)
        every { settings.get(CATALOGS_PTW_KAFKA_SHADOW_ENABLED) } answers { enabled }
        every { settings.get(CATALOGS_PTW_KAFKA_CANARY_CADENCE) } answers { cadence }
        stubDirectTransactor()
        val publishOffsetsMillis = mutableListOf<Long>()
        val startedAt = clock.currentTimeMillis()
        every { canary.publish(session, any(), any()) } answers {
            publishOffsetsMillis.add(clock.currentTimeMillis() - startedAt)
            when (publishOffsetsMillis.size) {
                1 -> cadence = DurationValue.ofSeconds(2)
                3 -> enabled = false
            }
            canaryKey()
        }

        task.doWork()

        assertThat(publishOffsetsMillis).containsExactly(0L, 2_000L, 4_000L)
    }

    @Test
    fun `stops mid-run when shadow setting is disabled and starts a fresh run next time`() {
        var enabled = true
        every { settings.get(CATALOGS_PTW_KAFKA_SHADOW_ENABLED) } answers { enabled }
        every { settings.get(CATALOGS_PTW_KAFKA_CANARY_CADENCE) } returns DurationValue.ofSeconds(5)
        stubDirectTransactor()
        val publications = mutableListOf<Publication>()
        every { canary.publish(session, any(), any()) } answers {
            publications.add(Publication(clock.currentTimeMillis(), secondArg(), thirdArg()))
            if (publications.size == 2 || publications.size == 3) {
                enabled = false
            }
            canaryKey()
        }

        task.doWork()
        enabled = true
        task.doWork()

        assertThat(publications).hasSize(3)
        assertThat(publications[0].runId).isEqualTo(publications[1].runId)
        assertThat(publications[0].sequence).isEqualTo(1)
        assertThat(publications[1].sequence).isEqualTo(2)
        assertThat(publications[2].runId).isNotEqualTo(publications[0].runId)
        assertThat(publications[2].sequence).isEqualTo(1)
    }

    @Test
    fun `recovers from transient publish failures within the same run`() {
        var enabled = true
        every { settings.get(CATALOGS_PTW_KAFKA_SHADOW_ENABLED) } answers { enabled }
        every { settings.get(CATALOGS_PTW_KAFKA_CANARY_CADENCE) } returns DurationValue.ofSeconds(5)
        stubDirectTransactor()
        val publications = mutableListOf<Publication>()
        var attempts = 0
        val startedAt = clock.currentTimeMillis()
        every { canary.publish(session, any(), any()) } answers {
            attempts++
            if (attempts in 1..2) {
                error("transient write error $attempts")
            }
            publications.add(Publication(clock.currentTimeMillis() - startedAt, secondArg(), thirdArg()))
            if (publications.size == 2) {
                enabled = false
            }
            canaryKey()
        }

        task.doWork()

        assertThat(attempts).isEqualTo(4)
        assertThat(publications.map { it.sequence }).containsExactly(3, 4)
        assertThat(publications.map { it.publishedAtMillis }).containsExactly(10_000L, 15_000L)
        assertThat(publications.map { it.runId }.distinct()).hasSize(1)
    }

    @Test
    fun `propagates persistent publish failure and releases the lock for a subsequent run`() {
        var enabled = true
        every { settings.get(CATALOGS_PTW_KAFKA_SHADOW_ENABLED) } answers { enabled }
        every { settings.get(CATALOGS_PTW_KAFKA_CANARY_CADENCE) } returns DurationValue.ofSeconds(5)
        stubDirectTransactor()
        val sequences = mutableListOf<Int>()
        var failuresRemaining = 3
        every { canary.publish(session, any(), any()) } answers {
            if (failuresRemaining > 0) {
                failuresRemaining--
                error("persistent write error")
            }
            sequences.add(thirdArg())
            enabled = false
            canaryKey()
        }

        assertThatThrownBy { task.doWork() }.isIllegalStateException().hasMessage("persistent write error")
        task.doWork()

        assertThat(sequences).containsExactly(1)
    }

    @Test
    fun `exits cleanly and preserves interrupt status when interrupted between iterations`() {
        val interruptingClock = object : Clock() {
            override fun nanoTime(): Long = clock.nanoTime()

            override fun currentTimeMillis(): Long = clock.currentTimeMillis()

            override fun sleepInterruptibly(milliseconds: Long, nanoseconds: Int) {
                throw InterruptedException("shutdown")
            }
        }
        val interruptingTask = PtwKafkaCanaryTask(
            settings = settings,
            clock = interruptingClock,
            leadershipProvider = leadershipProvider,
            transactor = transactor,
            canary = canary,
        )
        every { settings.get(CATALOGS_PTW_KAFKA_SHADOW_ENABLED) } returns true
        every { settings.get(CATALOGS_PTW_KAFKA_CANARY_CADENCE) } returns DurationValue.ofSeconds(5)
        stubDirectTransactor()
        val sequences = mutableListOf<Int>()
        every { canary.publish(session, any(), any()) } answers {
            sequences.add(thirdArg())
            canaryKey()
        }

        try {
            interruptingTask.doWork()

            assertThat(sequences).containsExactly(1)
            assertThat(Thread.currentThread().isInterrupted).isTrue()
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun `skips overlapping invocations while a run is already in progress`() {
        var enabled = true
        every { settings.get(CATALOGS_PTW_KAFKA_SHADOW_ENABLED) } answers { enabled }
        every { settings.get(CATALOGS_PTW_KAFKA_CANARY_CADENCE) } returns DurationValue.ofSeconds(5)
        stubDirectTransactor()
        val publishEntered = CountDownLatch(1)
        val releasePublish = CountDownLatch(1)
        val publications = mutableListOf<Publication>()
        every { canary.publish(session, any(), any()) } answers {
            publications.add(Publication(clock.currentTimeMillis(), secondArg(), thirdArg()))
            if (publications.size == 1) {
                publishEntered.countDown()
                assertThat(releasePublish.await(10, TimeUnit.SECONDS)).isTrue()
            }
            enabled = false
            canaryKey()
        }

        val failures = CopyOnWriteArrayList<Throwable>()
        val firstThread = Thread {
            runCatching { task.doWork() }.onFailure { failures.add(it) }
        }
        firstThread.start()
        assertThat(publishEntered.await(10, TimeUnit.SECONDS)).isTrue()

        task.doWork()

        releasePublish.countDown()
        firstThread.join(TimeUnit.SECONDS.toMillis(10))

        assertThat(failures).isEmpty()
        assertThat(publications).hasSize(1)
        assertThat(publications.single().sequence).isEqualTo(1)

        enabled = true
        task.doWork()

        assertThat(publications).hasSize(2)
        assertThat(publications[1].runId).isNotEqualTo(publications[0].runId)
        assertThat(publications[1].sequence).isEqualTo(1)
    }

    @ParameterizedTest
    @MethodSource("invalidDurations")
    fun `rejects durations outside one to five seconds`(invalid: DurationValue) {
        every { settings.get(CATALOGS_PTW_KAFKA_SHADOW_ENABLED) } returns true
        every { settings.get(CATALOGS_PTW_KAFKA_CANARY_CADENCE) } returns invalid

        assertThatThrownBy { task.doWork() }
            .isIllegalStateException()
            .hasMessage("PTW Kafka canary interval must be 1–5 seconds")
    }

    private fun stubDirectTransactor() {
        every {
            transactor.callPrimary(TransactionRetryStrategy.NO_RETRIES, any<(WriteSession) -> PostTransactionWorkKey>())
        } answers {
            secondArg<(WriteSession) -> PostTransactionWorkKey>().invoke(session)
        }
    }

    private fun canaryKey(): PostTransactionWorkKey = PostTransactionWorkKey(
        queueName = PtwKafkaCanaryPublisher.QUEUE_NAME,
        claimBucket = 0,
        workId = UUID.randomUUID(),
    )

    private data class Publication(
        val publishedAtMillis: Long,
        val runId: UUID,
        val sequence: Int,
    )

    companion object {
        @JvmStatic
        fun invalidDurations(): List<DurationValue> = listOf(
            DurationValue.zero,
            DurationValue.ofSeconds(-1),
            DurationValue.ofMillis(999),
            DurationValue.ofMillis(5001),
        )
    }
}
