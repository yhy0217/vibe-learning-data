package com.faire.homepage.critical_restocks

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Duration
import java.util.concurrent.CompletableFuture

private val DEFAULT_CACHE_TTL: Duration = Duration.ofMinutes(2)

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.LOGGED_IN_HOMEPAGE))

/**
 * The DLV2 scores the homepage computed for a retailer's Critical Restocks candidates, keyed by retailer and due-score
 * snapshot (`dueScoresComputedAt`) so entries invalidate automatically when daily due scores refresh. Reused by
 * `/home-components` and, when `dlv2ScoreCacheTtlMinutes > 0`, by subsequent `/home` requests.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class CriticalRestocksDlv2ScoresCache @Inject constructor(
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {
    private val cache = redisOnlyCacheProvider.getWithCaffeineCompatibility<String, CachedScores>(
        cacheName = "CriticalRestocksDlv2ScoresCache.scores",
        expireAfter = DEFAULT_CACHE_TTL,
        valueTypeLiteral = object : TypeLiteral<CachedScores>() {},
        cacheSerializationPerformance = CacheSerializationPerformance.V2,
        productArea = ProductArea.LOGGED_IN_HOMEPAGE,
    )

    /** Best-effort: never throws or waits on Redis, and logs a failed write. */
    fun put(
        retailerToken: Token<RETAILER>,
        dueScoresComputedAt: DateTime,
        scores: Map<Token<PRODUCT>, Double>,
        ttl: Duration? = null,
    ) {
        writeBestEffort(retailerToken, "write") {
            cache.setAsync(
                key = cacheKey(retailerToken, dueScoresComputedAt),
                value = CachedScores(scores.mapKeys { (token, _) -> token.id }),
                expiryOverride = ttl,
            )
        }
    }

    /** Best-effort: never throws or waits on Redis, and logs a failed delete. */
    fun clear(retailerToken: Token<RETAILER>, dueScoresComputedAt: DateTime) {
        writeBestEffort(retailerToken, "clear") { cache.deleteAsync(cacheKey(retailerToken, dueScoresComputedAt)) }
    }

    /** Null when nothing is stored, and also when the Redis read fails: the cache client reports those as misses. */
    fun get(retailerToken: Token<RETAILER>, dueScoresComputedAt: DateTime): Map<Token<PRODUCT>, Double>? =
        cache.get(cacheKey(retailerToken, dueScoresComputedAt))
            .value
            ?.scoresByProductToken
            ?.mapKeys { (token, _) -> token.toToken<PRODUCT>() }

    private fun cacheKey(retailerToken: Token<RETAILER>, dueScoresComputedAt: DateTime): String =
        "${retailerToken.id}:${dueScoresComputedAt.millis}"

    private fun writeBestEffort(
        retailerToken: Token<RETAILER>,
        operation: String,
        write: () -> CompletableFuture<Boolean>,
    ) {
        runCatching(write)
            .getOrElse { CompletableFuture.failedFuture(it) }
            .whenComplete { _, failure ->
                if (failure != null) {
                    slowLogger.warn(
                        key = "critical-restocks-dlv2-scores-cache-$operation-failed",
                        throwable = failure,
                        messageSupplier = { "Critical Restocks DLV2 scores cache $operation failed" },
                        metadataSupplier = { mapOf(LogMetadataKeys.RETAILER_TOKEN to retailerToken.id) },
                    )
                }
            }
    }

    data class CachedScores(val scoresByProductToken: Map<String, Double>)
}
