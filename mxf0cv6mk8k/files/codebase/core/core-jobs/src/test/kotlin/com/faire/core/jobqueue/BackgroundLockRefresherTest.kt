package com.faire.core.jobqueue

import com.faire.api.isIllegalArgumentException
import com.faire.api.isIllegalStateException
import com.faire.core.executors.FakeScheduledExecutorService
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

@TagProductArea(ProductArea.JOBS)
internal class BackgroundLockRefresherTest {
    private val clock = TestClock()
    private val executorService = FakeScheduledExecutorService.create(clock)
    private val backgroundLockRefresher = BackgroundLockRefresher(executorService)

    @Test
    fun `withLockRefreshInBackground returns when the block executes successfully`() {
        val result = backgroundLockRefresher.withLockRefreshInBackground(
            lockName = "my-job",
            lockRefresher = { }, // lock refreshed successfully
            refreshIntervalSeconds = 300,
        ) { "OK" }

        assertThat(result).isEqualTo("OK")
    }

    @Test
    fun `withLockRefreshInBackground propagates the exception when the block execution throws one`() {
        assertThatThrownBy {
            backgroundLockRefresher.withLockRefreshInBackground(
                lockName = "my-job",
                lockRefresher = { }, // lock refreshed successfully
                refreshIntervalSeconds = 300,
            ) { throw IllegalStateException("Must propagate this exception") }
        }.isIllegalStateException("Must propagate this exception")
    }

    @Test
    fun `withLockRefreshInBackground throws an IllegalStateException when the lock is lost during execution`() {
        assertThatThrownBy {
            backgroundLockRefresher.withLockRefreshInBackground(
                lockName = "my-job",
                lockRefresher = { throw RuntimeException("Cannot refresh, the lock is expired") },
                refreshIntervalSeconds = 300,
            ) { throwIfLockWasLost ->
                tick() // simulates the background task being executed
                throwIfLockWasLost() // lock expired, should throw error
            }
        }.isIllegalStateException("Lock my-job could not be refreshed during execution")
    }

    @Test
    fun `throwIfLockWasLost does not throw when lock refresh succeeds`() {
        assertThatCode {
            backgroundLockRefresher.withLockRefreshInBackground(
                lockName = "my-job",
                lockRefresher = { }, // lock refreshed successfully
                refreshIntervalSeconds = 300,
            ) { throwIfLockWasLost ->
                tick() // simulates the background task being executed
                throwIfLockWasLost() // lock was refreshed, should not throw
            }
        }.doesNotThrowAnyException()
    }

    @Test
    fun `can call throwIfLockWasLost multiple times when lock is still held`() {
        assertThatCode {
            backgroundLockRefresher.withLockRefreshInBackground(
                lockName = "my-job",
                lockRefresher = { }, // lock refreshed successfully
                refreshIntervalSeconds = 300,
            ) { throwIfLockWasLost ->
                repeat(5) {
                    tick() // simulates the background task being executed
                    throwIfLockWasLost() // lock was refreshed, should not throw
                }
            }
        }.doesNotThrowAnyException()
    }

    @Test
    fun `lock refresh continues to be called periodically`() {
        val refreshCount = AtomicInteger(0)
        val lockRefresher = {
            refreshCount.incrementAndGet()
            Unit
        }
        val refreshIntervalSeconds = 100L

        backgroundLockRefresher.withLockRefreshInBackground(
            lockName = "test-lock",
            lockRefresher = lockRefresher,
            refreshIntervalSeconds = refreshIntervalSeconds,
        ) { throwIfLockWasLost ->
            // First refresh
            tick()
            assertThat(refreshCount.get()).isEqualTo(1)

            // Second refresh
            tick(advanceSeconds = refreshIntervalSeconds)
            assertThat(refreshCount.get()).isEqualTo(2)

            // Third refresh
            tick(advanceSeconds = refreshIntervalSeconds)
            assertThat(refreshCount.get()).isEqualTo(3)

            throwIfLockWasLost()
            "success"
        }
    }

    @Test
    fun `lock failure is detected after some refreshes succeed`() {
        val refreshCount = AtomicInteger(0)
        val lockRefresher = {
            val count = refreshCount.incrementAndGet()
            if (count >= 2) {
                throw RuntimeException("Lock lost after $count attempts")
            }
        }
        val refreshIntervalSeconds = 60L

        assertThatThrownBy {
            backgroundLockRefresher.withLockRefreshInBackground(
                lockName = "test-lock",
                lockRefresher = lockRefresher,
                refreshIntervalSeconds = refreshIntervalSeconds,
            ) { throwIfLockWasLost ->
                // First refresh succeeds
                tick()
                throwIfLockWasLost()

                // Second refresh fails, but we need to call throwIfLockWasLost to detect it
                tick(advanceSeconds = refreshIntervalSeconds)
                throwIfLockWasLost() // This should throw
            }
        }.isIllegalStateException("Lock test-lock could not be refreshed during execution")

        assertThat(refreshCount.get()).isEqualTo(2)
    }

    @Test
    fun `withLockRefreshInBackground requires minimum 10 second refresh interval`() {
        assertThatThrownBy {
            backgroundLockRefresher.withLockRefreshInBackground(
                lockName = "test-job",
                lockRefresher = { },
                refreshIntervalSeconds = 5,
                block = { },
            )
        }.isIllegalArgumentException("Refresh interval must be greater than or equal to 10 seconds")
    }

    @Test
    fun `withLockRefreshInBackground accepts exactly 10 second refresh interval`() {
        assertThatCode {
            backgroundLockRefresher.withLockRefreshInBackground(
                lockName = "test-job",
                lockRefresher = { },
                refreshIntervalSeconds = 10,
                block = { },
            )
        }.doesNotThrowAnyException()
    }

    private fun tick(advanceSeconds: Long = 0L) {
        clock.advance(Duration.ofSeconds(advanceSeconds))
        executorService.tick()
    }
}
