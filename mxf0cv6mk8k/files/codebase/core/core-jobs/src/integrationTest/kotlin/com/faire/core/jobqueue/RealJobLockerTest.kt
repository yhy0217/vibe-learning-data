package com.faire.core.jobqueue

import com.faire.cluster.lock.redis.RefreshableRedisLockModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.redis.FakeRedisClient
import com.faire.persistence.redis.FakeRedisModule
import com.faire.persistence.redis.key.RedisStringKey
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

private const val LOCK_NAME = "lock-name"
private val REDIS_LOCK_KEY = RedisStringKey(LOCK_NAME)

@TagProductArea(ProductArea.JOBS)
internal class RealJobLockerTest {
    @get:Rule
    val rule: FaireTestRule = FairePersistenceTestRule.Builder()
        .extraModules(
            FakeRedisModule,
            RefreshableRedisLockModule,
        )
        .build()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobLocker: RealJobLocker

    @Inject
    private lateinit var redisClient: FakeRedisClient

    private var workDone: Boolean = false

    @Before
    fun setup() {
        workDone = false
    }

    @Test
    fun `do work if lock is available`() {
        val jobRunResult = jobLocker.getLockAndDoWork(LOCK_NAME) {
            workDone = true
            assertThat(redisClient.exists(REDIS_LOCK_KEY).get()).isTrue()
            return@getLockAndDoWork JobRun.done()
        }

        assertThat(workDone).isTrue()
        assertThat(jobRunResult.state).isEqualTo(RunState.DONE)
        assertThat(redisClient.exists(REDIS_LOCK_KEY).get()).isFalse()
    }

    @Test
    fun `can refresh lock if not expired`() {
        val startTime = clock.currentDateTime()

        jobLocker.getLockAndDoWork(LOCK_NAME, 5.minutes) { lockRefresher ->
            assertThat(redisClient.getInternalValue(REDIS_LOCK_KEY)!!.expireAt)
                .isEqualTo(startTime.plusMinutes(5))

            clock.advance((5 * 60 * 1000) - 1) // 5 minutes - 1 millisecond
            lockRefresher.refreshLockOrThrow()

            assertThat(redisClient.getInternalValue(REDIS_LOCK_KEY)!!.expireAt)
                .isEqualTo(startTime.plusMinutes(10).minusMillis(1))

            return@getLockAndDoWork JobRun.done()
        }

        assertThat(redisClient.exists(REDIS_LOCK_KEY).get()).isFalse()
    }

    @Test
    fun `skip job if lock is unavailable`() {
        redisClient.set(REDIS_LOCK_KEY, "taken").get()

        val jobRunResult = jobLocker.getLockAndDoWork(LOCK_NAME) {
            workDone = true
            return@getLockAndDoWork JobRun.done()
        }

        assertThat(workDone).isFalse()
        with(jobRunResult) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Unable to acquire lock lock-name")
        }
    }

    @Test
    fun `caller can override lock-not-acquired result`() {
        redisClient.set(REDIS_LOCK_KEY, "taken").get()

        val myRetry = { reason: String -> JobRun.retry("$reason. Retrying") }
        val jobRunResult = jobLocker.getLockAndDoWork(LOCK_NAME, handleNotAcquired = myRetry) {
            workDone = true
            return@getLockAndDoWork JobRun.done()
        }

        assertThat(workDone).isFalse()
        with(jobRunResult) {
            assertThat(state).isEqualTo(RunState.RETRY)
            assertThat(message).isEqualTo("Unable to acquire lock lock-name. Retrying")
        }
    }

    @Test
    fun `abort job if lock expires before work`() {
        var workDoneBeforeLockExpires = false

        val jobRunResult = jobLocker.getLockAndDoWork(LOCK_NAME, 5.minutes) { lockRefresher ->
            workDoneBeforeLockExpires = true

            clock.advance((5 * 60 * 1000) + 1) // 5 minutes + 1 millisecond
            lockRefresher.refreshLockOrThrow()

            workDone = true
            return@getLockAndDoWork JobRun.done()
        }

        assertThat(workDoneBeforeLockExpires).isTrue()
        assertThat(workDone).isFalse()
        with(jobRunResult) {
            assertThat(state).isEqualTo(RunState.ABORTED)
            assertThat(message).startsWith("Lock for lock-name expired after 300001 millis.")
        }
        assertThat(redisClient.exists(REDIS_LOCK_KEY).get()).isFalse()

        assertThat(TestErrorAppender.takeLastMessageContaining("Lock Refresh Failure for lock-name")).isNotNull()
    }

    @Test
    fun `abort job if lock is taken before work`() {
        var workDoneBeforeLockTaken = false

        val jobRunResult = jobLocker.getLockAndDoWork(LOCK_NAME) { lockRefresher ->
            workDoneBeforeLockTaken = true

            redisClient.set(REDIS_LOCK_KEY, "taken").get()
            lockRefresher.refreshLockOrThrow()

            workDone = true
            return@getLockAndDoWork JobRun.done()
        }

        assertThat(workDoneBeforeLockTaken).isTrue()
        assertThat(workDone).isFalse()
        with(jobRunResult) {
            assertThat(state).isEqualTo(RunState.ABORTED)
            assertThat(message).isEqualTo("Lock for lock-name was lost after 0 millis.")
        }

        assertThat(TestErrorAppender.takeLastMessageContaining("Lock Refresh Failure for lock-name")).isNotNull()
    }
}
