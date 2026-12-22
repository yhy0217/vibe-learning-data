package com.faire.homepage

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineConfigOverride
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.product.ProductsCache
import com.faire.retailers.BestSellersProductsDataProvider
import com.github.benmanes.caffeine.cache.LoadingCache
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration
import java.util.concurrent.atomic.AtomicLong

private val logger = Logger.getLogger(ProductArea.LOGGED_IN_HOMEPAGE)
private val CACHE_TTL = Duration.ofHours(1)
private val REFRESH_AFTER = Duration.ofMinutes(15)
private val VALIDATION_FAILURE_COOLDOWN = Duration.ofMinutes(1)
private val VALIDATION_TIME_BUDGET = Duration.ofSeconds(5)
private const val CACHE_EXPIRY_JITTER_PERCENTAGE = 0.1
private const val VALIDATION_BATCH_SIZE = 500
private const val STALE_TOKENS_LOG_SAMPLE_SIZE = 10

/**
 * Best sellers fallback tokens that are still for sale, validated against [ProductsCache] once and shared by every
 * retailer and pod, instead of being re-validated on each fallback request.
 *
 * The fallback is rarely hit and, when search sheds load, suddenly hit by many requests at once. Validating per
 * request multiplies cache misses (deleted products never stay cached) onto the products cache's datastores exactly
 * when the system is struggling, so the validated set lives in a Redis-backed cache and is refreshed in the
 * background. Entries added to the snapshot or pulled from sale between refreshes are handled like any stale entry
 * before validation existed: they are dropped later during tile enrichment.
 *
 * Validation runs in bounded batches so no single products cache call grows with the list. The cache coalesces loads
 * within a pod only, so pods that miss Redis at the same time each validate once.
 *
 * If validation fails, the unfiltered tokens are served and validation is not retried for
 * [VALIDATION_FAILURE_COOLDOWN], so a struggling products cache is not hit by every fallback request. Requests
 * waiting on a load that fails give up without retrying it, because the cache would otherwise run the loader again
 * for each of them in turn. A refresh that fails keeps the previous in-memory set until it expires, and is never
 * answered with an old set, which would be written back to Redis with a fresh TTL. Validation as a whole gives up
 * after [VALIDATION_TIME_BUDGET] so a slow products cache cannot hold requests for the full list.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomeFeedFallbackTokensProvider @Inject constructor(
    private val bestSellersProductsDataProvider: BestSellersProductsDataProvider,
    private val productsCache: ProductsCache,
    private val clock: Clock,
    caffeineProvider: CaffeineProvider,
) {
    private val validatedTokens: LoadingCache<Unit, Set<Token<PRODUCT>>> =
        caffeineProvider.getWithRedisCaching(
            expireAfter = CACHE_TTL,
            cacheName = "HomeFeedFallbackTokensProvider.validatedTokens",
            valueTypeLiteral = object : TypeLiteral<Set<Token<PRODUCT>>>() {},
            batchLoadFunction = { mapOf(Unit to loadValidatedTokens()) },
            maximumSize = 1,
            configOverride = CaffeineConfigOverride(refreshAfter = REFRESH_AFTER, expiryJitterPercentage = CACHE_EXPIRY_JITTER_PERCENTAGE),
            serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.LOGGED_IN_HOMEPAGE,
        )

    private val retryValidationAtMillis = AtomicLong(0)

    fun getEligibleTokens(): Set<Token<PRODUCT>> {
        return try {
            validatedTokens.get(Unit)!!
        } catch (e: Exception) {
            if (generateSequence<Throwable>(e) { it.cause }.none { it is ValidationFailedException }) {
                logger.warn(e, "Failed to read validated best sellers fallback tokens, serving unfiltered")
            }
            bestSellersProductsDataProvider.get()
        }
    }

    private fun loadValidatedTokens(): Set<Token<PRODUCT>> {
        if (clock.currentTimeMillis() < retryValidationAtMillis.get()) {
            throw ValidationFailedException("Best sellers fallback token validation is backing off", null)
        }
        return try {
            validateTokens()
        } catch (e: Exception) {
            retryValidationAtMillis.set(clock.currentTimeMillis() + VALIDATION_FAILURE_COOLDOWN.toMillis())
            logger.warn(e, "Failed to validate best sellers fallback tokens, serving unfiltered")
            throw ValidationFailedException("Failed to validate best sellers fallback tokens", e)
        }
    }

    private fun validateTokens(): Set<Token<PRODUCT>> {
        val allTokens = bestSellersProductsDataProvider.get()
        val deadlineMillis = clock.currentTimeMillis() + VALIDATION_TIME_BUDGET.toMillis()
        val eligibleTokens = allTokens.chunked(VALIDATION_BATCH_SIZE).flatMapTo(mutableSetOf()) { batch ->
            check(clock.currentTimeMillis() < deadlineMillis) {
                "Validating best sellers fallback tokens exceeded $VALIDATION_TIME_BUDGET"
            }
            productsCache.getProductsByTokens(batch)
                .filterValues { it.isForSale }
                .keys
        }
        val staleTokens = allTokens - eligibleTokens
        if (staleTokens.isNotEmpty()) {
            logger.warn(
                "Dropped stale best sellers fallback tokens",
                CustomLogDetails.metadata(
                    "staleCount" to staleTokens.size,
                    "staleTokensSample" to staleTokens.take(STALE_TOKENS_LOG_SAMPLE_SIZE).map { it.id },
                ),
            )
        }
        check(eligibleTokens.isNotEmpty()) { "No best sellers fallback tokens are eligible" }
        return eligibleTokens
    }

    private class ValidationFailedException(message: String, cause: Throwable?) : RuntimeException(message, cause)
}
