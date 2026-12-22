package com.faire.catalogs.post_transaction_work

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.TestRequest
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@TagProductArea(ProductArea.COCKROACH_DB)
internal class PostTransactionWorkQueueConfigTest {
    private val handler = FakePostTransactionWorkHandler<TestRequest>()

    private fun validConfig(
        queueName: String = "test_queue",
        claimBatchSize: Int = PostTransactionWorkQueueConfig.DEFAULT_CLAIM_BATCH_SIZE,
        claimTimeout: Duration = PostTransactionWorkQueueConfig.DEFAULT_CLAIM_TIMEOUT,
        maxAttempts: Int = PostTransactionWorkQueueConfig.DEFAULT_MAX_ATTEMPTS,
        maxReclaimCycles: Int = PostTransactionWorkQueueConfig.DEFAULT_MAX_RECLAIM_CYCLES,
        initialBackoff: Duration = PostTransactionWorkQueueConfig.DEFAULT_INITIAL_BACKOFF,
        maxBackoff: Duration = PostTransactionWorkQueueConfig.DEFAULT_MAX_BACKOFF,
    ): PostTransactionWorkQueueConfig<TestRequest> = PostTransactionWorkQueueConfig(
        queueName = queueName,
        payloadAdapter = TestRequest.ADAPTER,
        handler = handler,
        owningProductArea = ProductArea.COCKROACH_DB,
        dynamicConfigProvider = { PostTransactionWorkDynamicConfig(claimLeases = 16) },
        claimTimeout = claimTimeout,
        maxAttempts = maxAttempts,
        maxReclaimCycles = maxReclaimCycles,
        initialBackoff = initialBackoff,
        maxBackoff = maxBackoff,
        claimBatchSize = claimBatchSize,
    )

    @Test
    fun `defaults match design doc values`() {
        assertThat(PostTransactionWorkQueueConfig.DEFAULT_CLAIM_BATCH_SIZE).isEqualTo(10)
        assertThat(PostTransactionWorkQueueConfig.DEFAULT_CLAIM_TIMEOUT).isEqualTo(2.minutes)
        assertThat(PostTransactionWorkQueueConfig.DEFAULT_MAX_ATTEMPTS).isEqualTo(8)
        assertThat(PostTransactionWorkQueueConfig.DEFAULT_MAX_RECLAIM_CYCLES).isEqualTo(5)
        assertThat(PostTransactionWorkQueueConfig.DEFAULT_INITIAL_BACKOFF).isEqualTo(10.seconds)
        assertThat(PostTransactionWorkQueueConfig.DEFAULT_MAX_BACKOFF).isEqualTo(15.minutes)
    }

    @Test
    fun `valid config uses defaults for optional fields`() {
        val config = validConfig()
        assertThat(config.shardSpace.claimBuckets).isEqualTo(256)
        assertThat(config.claimBatchSize).isEqualTo(10)
        assertThat(config.claimTimeout).isEqualTo(2.minutes)
        assertThat(config.maxAttempts).isEqualTo(8)
        assertThat(config.maxReclaimCycles).isEqualTo(5)
        assertThat(config.initialBackoff).isEqualTo(10.seconds)
        assertThat(config.maxBackoff).isEqualTo(15.minutes)
    }

    @Test
    fun `blank queueName is rejected`() {
        assertThatThrownBy { validConfig(queueName = "  ") }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("queueName must not be blank")
    }

    @Test
    fun `claimBatchSize must be positive`() {
        assertThatThrownBy { validConfig(claimBatchSize = 0) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("claimBatchSize must be positive")
    }

    @Test
    fun `claimTimeout must be positive`() {
        assertThatThrownBy { validConfig(claimTimeout = Duration.ZERO) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("claimTimeout must be positive")
    }

    @Test
    fun `maxAttempts must be positive`() {
        assertThatThrownBy { validConfig(maxAttempts = 0) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("maxAttempts must be positive")
    }

    @Test
    fun `maxReclaimCycles must be at least 2`() {
        assertThatThrownBy { validConfig(maxReclaimCycles = 1) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("maxReclaimCycles must be at least 2")
        assertThatThrownBy { validConfig(maxReclaimCycles = 0) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("maxReclaimCycles must be at least 2")
    }

    @Test
    fun `initialBackoff must be positive`() {
        assertThatThrownBy { validConfig(initialBackoff = Duration.ZERO) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("initialBackoff must be positive")
    }

    @Test
    fun `maxBackoff must be positive`() {
        assertThatThrownBy { validConfig(maxBackoff = Duration.ZERO) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("maxBackoff must be positive")
    }

    @Test
    fun `maxBackoff must be at least initialBackoff`() {
        assertThatThrownBy { validConfig(initialBackoff = 10.minutes, maxBackoff = 1.minutes) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("maxBackoff (1m) must be >= initialBackoff (10m)")
    }

    @Test
    fun `maxBackoff equal to initialBackoff is valid`() {
        val config = validConfig(initialBackoff = 5.minutes, maxBackoff = 5.minutes)
        assertThat(config.initialBackoff).isEqualTo(config.maxBackoff)
    }

    @Test
    fun `owner is the given product area and priority defaults to NORMAL`() {
        val config = validConfig()

        assertThat(config.owningProductArea).isEqualTo(ProductArea.COCKROACH_DB)
        assertThat(config.priority).isEqualTo(PostTransactionWorkPriority.NORMAL)
    }
}
