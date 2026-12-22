package com.faire.carts.v2

import com.faire.api.isTooManyRequests
import com.faire.carts.CartSetting.CART_UPDATE_COALESCING_LOCK_GIVE_UP_TIME
import com.faire.carts.CartSetting.CART_UPDATE_LOCK_DURATION_MS
import com.faire.cluster.lock.GlobalLock
import com.faire.cluster.lock.wrapper.LockMigrationWorkload
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.NoopGlobalLock
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class CartUpdateCoalescingLockTest {

    private val cartToken: Token<CART> = Token.generate()

    private val settings = mockk<Settings> {
        every { get(CART_UPDATE_LOCK_DURATION_MS) } returns 3_000L
        every { get(CART_UPDATE_COALESCING_LOCK_GIVE_UP_TIME) } returns 500L
    }

    @BeforeEach
    fun setUp() {
        Logger.filterLogLevel = LogLevel.WARN
        Logger.addExternalLoggerFactory(TestWarningAppender.getFactory())
        TestWarningAppender.reset()
    }

    @AfterEach
    fun tearDown() {
        TestWarningAppender.reset()
    }

    @Test
    fun `returns action result when lock is available`() {
        val lock = createLock(globalLock = FakeGlobalLock(FakeGlobalLock.Behavior.EXECUTE))

        val result = lock.withLock(cartToken) { "updated" }

        assertThat(result).isEqualTo("updated")
    }

    @Test
    fun `throws too many requests when lock cannot be acquired`() {
        val lock = createLock(globalLock = FakeGlobalLock(FakeGlobalLock.Behavior.COULD_NOT_LOCK))

        assertThatThrownBy {
            lock.withLock(cartToken) { "should not run" }
        }.isTooManyRequests()
    }

    @Test
    fun `logs warning and returns action result when lock infrastructure is unavailable`() {
        val lock = createLock(globalLock = FakeGlobalLock(FakeGlobalLock.Behavior.REDIS_UNAVAILABLE))

        val result = lock.withLock(cartToken) { "fail-open-result" }

        assertThat(result).isEqualTo("fail-open-result")
        assertThat(TestWarningAppender.takeLastMessageContaining("coalescing lock unavailable")).isNotNull()
    }

    @Test
    fun `throws when called inside a transaction`() {
        val lock = createLock(
            globalLock = FakeGlobalLock(FakeGlobalLock.Behavior.EXECUTE),
            inTransaction = true,
        )

        assertThatThrownBy {
            lock.withLock(cartToken) { "should not run" }
        }.isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `propagates action exceptions thrown inside the lock`() {
        val lock = createLock(globalLock = FakeGlobalLock(FakeGlobalLock.Behavior.EXECUTE))

        assertThatThrownBy {
            lock.withLock(cartToken) { error("action failed") }
        }.hasMessage("action failed")

        assertThat(TestWarningAppender.messages).isEmpty()
    }

    private fun createLock(
        globalLock: GlobalLock,
        inTransaction: Boolean = false,
    ): CartUpdateCoalescingLock {
        val transactor = mockk<Transactor>()
        every { transactor.inTransaction() } returns inTransaction
        return CartUpdateCoalescingLock(
            globalLock = globalLock,
            transactor = transactor,
            settings = settings,
        )
    }

    private class FakeGlobalLock(
        private val behavior: Behavior,
    ) : GlobalLock by NoopGlobalLock() {
        override fun <T> tryRunWithLock(
            lockName: String,
            lockDurationMillis: Long,
            giveUpTimeMillis: Long?,
            lockValue: String,
            workload: LockMigrationWorkload,
            runnable: () -> T,
        ): GlobalLock.RunResult<T> {
            return when (behavior) {
                Behavior.EXECUTE -> GlobalLock.RunResult.Executed(runnable(), lockAttemptsMade = 1)
                Behavior.COULD_NOT_LOCK -> GlobalLock.RunResult.CouldNotLock(lockAttemptsMade = 1)
                Behavior.REDIS_UNAVAILABLE -> throw RedisConnectionException("redis unavailable")
            }
        }

        enum class Behavior {
            EXECUTE,
            COULD_NOT_LOCK,
            REDIS_UNAVAILABLE,
        }
    }

    private class RedisConnectionException(message: String) : RuntimeException(message)
}
