package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.RedisKeyFactory
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.WriteModeAdjudicator
import com.faire.layout.product.ProductOptionsWireCacheHealJob
import com.faire.persistence.redis.RedisClient
import com.faire.persistence.redis.key.RedisKey
import com.faire.product_detail_page.metrics.ProductOptionsWireCacheMismatchMetric
import com.faire.product_detail_page.metrics.ProductOptionsWireCacheMismatchMetric.Outcome
import com.faire.product_detail_page.producers.ProductOptionsWireCacheMismatchDetector.MismatchReason
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE)
private const val HEAL_DEDUPE_CACHE_NAME = "pdp_product_options_wire_cache_heal_dedupe"
private const val HEAL_DEDUPE_VALUE = "1"
private const val HEAL_DEDUPE_TTL_MILLIS = 300_000L
private val HEAL_PUBLISH_DELAY: Duration = Duration.ofSeconds(30)
private const val WIRE_CACHE_MISMATCH_LOG_KEY = "product-options-wire-cache-mismatch"
private const val WIRE_CACHE_HEAL_ENQUEUE_FAILED_LOG_KEY = "product-options-wire-cache-heal-enqueue-failed"
private const val WIRE_CACHE_HEAL_DEDUPE_RELEASE_FAILED_LOG_KEY = "product-options-wire-cache-heal-dedupe-release-failed"

/**
 * Deduplicates and asynchronously enqueues [ProductOptionsWireCacheHealJob] after a wire-cache option mismatch
 * is detected on `/product-detail-page`. Always fails open so request serving is never blocked.
 */
@Singleton
internal class ProductOptionsWireCacheHealEnqueuer @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val redisClient: RedisClient,
    private val redisKeyFactory: RedisKeyFactory,
    private val writeModeAdjudicator: WriteModeAdjudicator,
) {
    private val slowLogger = SlowLogger(logger)

    fun enqueueIfNeeded(
        productToken: Token<PRODUCT>,
        reason: MismatchReason,
        cachedOptionsCount: Int,
        dbOptionsCount: Int,
    ) {
        slowLogger.warn(
            key = WIRE_CACHE_MISMATCH_LOG_KEY,
            messageSupplier = { "Product options wire cache mismatch detected; serving fresh product" },
        ) {
            CustomLogDetails.metadata(
                "productToken" to productToken.id,
                "reason" to reason.name,
                "cachedOptionsCount" to cachedOptionsCount,
                "dbOptionsCount" to dbOptionsCount,
            )
        }

        var claimed = false
        var dedupeKey: RedisKey? = null
        try {
            if (writeModeAdjudicator.isReadOnly()) {
                recordOutcome(outcome = Outcome.HEAL_SKIPPED_READ_ONLY, reason = reason)
                return
            }

            val key = redisKeyFactory.create(
                cacheName = HEAL_DEDUPE_CACHE_NAME,
                key = productToken.id,
                productArea = ProductArea.PRODUCT_PAGE,
            )
            dedupeKey = key
            claimed = redisClient.setIfNotPresent(
                key = key,
                value = HEAL_DEDUPE_VALUE,
                expireMillis = HEAL_DEDUPE_TTL_MILLIS,
            )
            if (!claimed) {
                recordOutcome(outcome = Outcome.HEAL_DEDUPED, reason = reason)
                return
            }

            jobPublisher.publish(
                job = ProductOptionsWireCacheHealJob(productToken = productToken.id),
                delay = HEAL_PUBLISH_DELAY,
            )
            recordOutcome(outcome = Outcome.HEAL_ENQUEUED, reason = reason)
        } catch (e: Exception) {
            val keyToRelease = dedupeKey
            if (claimed && keyToRelease != null) {
                releaseDedupeKey(keyToRelease, productToken)
            }
            slowLogger.warn(
                key = WIRE_CACHE_HEAL_ENQUEUE_FAILED_LOG_KEY,
                throwable = e,
                messageSupplier = { "Failed to enqueue ProductOptionsWireCacheHealJob after wire cache mismatch" },
            ) {
                CustomLogDetails.metadata(
                    "productToken" to productToken.id,
                    "reason" to reason.name,
                )
            }
            recordOutcome(outcome = Outcome.HEAL_ENQUEUE_FAILED, reason = reason)
        }
    }

    private fun recordOutcome(outcome: Outcome, reason: MismatchReason) {
        ProductOptionsWireCacheMismatchMetric.increment(
            ProductOptionsWireCacheMismatchMetric.Labels.OUTCOME withValue outcome,
            ProductOptionsWireCacheMismatchMetric.Labels.REASON withValue reason,
        )
    }

    private fun releaseDedupeKey(dedupeKey: RedisKey, productToken: Token<PRODUCT>) {
        try {
            redisClient.delete(dedupeKey)
        } catch (e: Exception) {
            slowLogger.warn(
                key = WIRE_CACHE_HEAL_DEDUPE_RELEASE_FAILED_LOG_KEY,
                throwable = e,
                messageSupplier = { "Failed to release wire cache heal dedupe key after publish failure" },
            ) {
                CustomLogDetails.metadata("productToken" to productToken.id)
            }
        }
    }
}
