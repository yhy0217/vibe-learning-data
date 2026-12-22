package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.RedisKeyFactory
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.session.WriteModeAdjudicator
import com.faire.layout.product.ProductOptionsWireCacheHealJob
import com.faire.persistence.redis.RedisClient
import com.faire.persistence.redis.key.RedisKey
import com.faire.persistence.redis.key.RedisStringKey
import com.faire.product_detail_page.metrics.ProductOptionsWireCacheMismatchMetric
import com.faire.product_detail_page.metrics.ProductOptionsWireCacheMismatchMetric.Outcome
import com.faire.product_detail_page.producers.ProductOptionsWireCacheMismatchDetector.MismatchReason
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.Duration

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductOptionsWireCacheHealEnqueuerTest {
    private val jobPublisher = mockk<JobPublisher>()
    private val redisClient = mockk<RedisClient>()
    private val redisKeyFactory = mockk<RedisKeyFactory>()
    private val writeModeAdjudicator = mockk<WriteModeAdjudicator>()
    private val publishedHealJobs = mutableListOf<Pair<ProductOptionsWireCacheHealJob, Duration>>()
    private val claimedTtlsMillis = mutableListOf<Long>()
    private val deletedKeys = mutableListOf<RedisKey>()

    private val enqueuer = ProductOptionsWireCacheHealEnqueuer(
        jobPublisher = jobPublisher,
        redisClient = redisClient,
        redisKeyFactory = redisKeyFactory,
        writeModeAdjudicator = writeModeAdjudicator,
    )

    private val productToken = Token.generate<PRODUCT>()
    private val dedupeKey = RedisStringKey("pdp_product_options_wire_cache_heal_dedupe:${productToken.id}")

    @BeforeEach
    fun setUp() {
        publishedHealJobs.clear()
        claimedTtlsMillis.clear()
        deletedKeys.clear()
        every { writeModeAdjudicator.isReadOnly() } returns false
        every {
            redisKeyFactory.create(
                cacheName = any(),
                key = productToken.id,
                productArea = ProductArea.PRODUCT_PAGE,
            )
        } returns dedupeKey
        every { redisClient.setIfNotPresent(dedupeKey, "1", any()) } answers {
            claimedTtlsMillis.add(thirdArg())
            true
        }
        every { redisClient.delete(any<RedisKey>()) } answers {
            deletedKeys.add(firstArg())
            true
        }
        every { jobPublisher.publish(any<ProductOptionsWireCacheHealJob>(), any<Duration>()) } answers {
            publishedHealJobs.add(firstArg<ProductOptionsWireCacheHealJob>() to secondArg())
        }
    }

    @Test
    fun `publishes delayed heal job and records HEAL_ENQUEUED when dedupe key is claimed`() {
        enqueue(reason = MismatchReason.OPTION_VERSION_BEHIND)

        assertThat(claimedTtlsMillis).containsExactly(300_000L)
        assertThat(publishedHealJobs).containsExactly(
            ProductOptionsWireCacheHealJob(productToken = productToken.id) to Duration.ofSeconds(30),
        )
        assertThat(deletedKeys).isEmpty()
        assertOutcomeRecorded(Outcome.HEAL_ENQUEUED, MismatchReason.OPTION_VERSION_BEHIND)
    }

    @Test
    fun `skips publishing and records HEAL_DEDUPED when dedupe key is already held`() {
        every { redisClient.setIfNotPresent(dedupeKey, "1", any()) } returns false

        enqueue(reason = MismatchReason.OPTION_VERSION_BEHIND)

        assertThat(publishedHealJobs).isEmpty()
        assertThat(deletedKeys).isEmpty()
        assertOutcomeRecorded(Outcome.HEAL_DEDUPED, MismatchReason.OPTION_VERSION_BEHIND)
    }

    @Test
    fun `skips redis claim and publishing in read-only write mode`() {
        every { writeModeAdjudicator.isReadOnly() } returns true

        enqueue(reason = MismatchReason.OPTION_SET_DIFFERS, cachedOptionsCount = 0)

        assertThat(claimedTtlsMillis).isEmpty()
        assertThat(publishedHealJobs).isEmpty()
        assertThat(deletedKeys).isEmpty()
        assertOutcomeRecorded(Outcome.HEAL_SKIPPED_READ_ONLY, MismatchReason.OPTION_SET_DIFFERS)
    }

    @Test
    fun `stays fail-open and records HEAL_ENQUEUE_FAILED when write-mode check throws`() {
        every { writeModeAdjudicator.isReadOnly() } throws IllegalStateException("scope unavailable")

        enqueue(reason = MismatchReason.OPTION_VERSION_BEHIND)

        assertThat(claimedTtlsMillis).isEmpty()
        assertThat(publishedHealJobs).isEmpty()
        assertThat(deletedKeys).isEmpty()
        assertOutcomeRecorded(Outcome.HEAL_ENQUEUE_FAILED, MismatchReason.OPTION_VERSION_BEHIND)
    }

    @Test
    fun `releases dedupe key and records HEAL_ENQUEUE_FAILED when publishing throws`() {
        every {
            jobPublisher.publish(any<ProductOptionsWireCacheHealJob>(), any<Duration>())
        } throws IllegalStateException("sqs down")

        enqueue(reason = MismatchReason.FIELD_DIFFERS_SAME_VERSION)

        assertThat(deletedKeys).containsExactly(dedupeKey)
        assertOutcomeRecorded(Outcome.HEAL_ENQUEUE_FAILED, MismatchReason.FIELD_DIFFERS_SAME_VERSION)
    }

    @Test
    fun `stays fail-open when releasing dedupe key also throws after publish failure`() {
        every {
            jobPublisher.publish(any<ProductOptionsWireCacheHealJob>(), any<Duration>())
        } throws IllegalStateException("sqs down")
        every { redisClient.delete(any<RedisKey>()) } answers {
            deletedKeys.add(firstArg())
            throw IllegalStateException("redis down")
        }

        enqueue(reason = MismatchReason.OPTION_VERSION_BEHIND)

        assertThat(deletedKeys).containsExactly(dedupeKey)
        assertOutcomeRecorded(Outcome.HEAL_ENQUEUE_FAILED, MismatchReason.OPTION_VERSION_BEHIND)
    }

    @Test
    fun `does not publish or delete dedupe key when redis claim throws`() {
        every { redisClient.setIfNotPresent(dedupeKey, "1", any()) } throws IllegalStateException("redis down")

        enqueue(reason = MismatchReason.OPTION_VERSION_BEHIND)

        assertThat(publishedHealJobs).isEmpty()
        assertThat(deletedKeys).isEmpty()
        assertOutcomeRecorded(Outcome.HEAL_ENQUEUE_FAILED, MismatchReason.OPTION_VERSION_BEHIND)
    }

    private fun enqueue(
        reason: MismatchReason,
        cachedOptionsCount: Int = 1,
        dbOptionsCount: Int = 1,
    ) {
        enqueuer.enqueueIfNeeded(
            productToken = productToken,
            reason = reason,
            cachedOptionsCount = cachedOptionsCount,
            dbOptionsCount = dbOptionsCount,
        )
    }

    private fun assertOutcomeRecorded(
        outcome: Outcome,
        reason: MismatchReason,
    ) {
        MetricAssert.assertThatMetric(ProductOptionsWireCacheMismatchMetric)
            .withLabels(
                ProductOptionsWireCacheMismatchMetric.Labels.OUTCOME withValue outcome,
                ProductOptionsWireCacheMismatchMetric.Labels.REASON withValue reason,
            )
            .hasCountOf(1)
    }
}
