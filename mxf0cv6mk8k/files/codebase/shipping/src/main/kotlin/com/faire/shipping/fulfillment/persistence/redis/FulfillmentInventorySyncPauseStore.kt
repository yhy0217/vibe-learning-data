package com.faire.shipping.fulfillment.persistence.redis

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.redis.RedisClient
import com.faire.persistence.redis.key.RedisKey
import com.faire.persistence.redis.key.RedisStringKey
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

private val PAUSE_DURATION: Duration = Duration.ofHours(2)

/**
 * Best-effort, per-brand pause of the warehouse inventory sync, held as a Redis key that expires on its own so a
 * caller that never resumes only skips a few sync cycles.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentInventorySyncPauseStore @Inject constructor(
    private val redisClient: RedisClient,
) {
    fun pause(brandToken: Token<BRAND>) {
        redisClient.setWithExpiry(pauseKey(brandToken), "1", expireMillis = PAUSE_DURATION.toMillis())
    }

    fun resume(brandToken: Token<BRAND>) {
        redisClient.delete(pauseKey(brandToken))
    }

    fun isPaused(brandToken: Token<BRAND>): Boolean {
        return try {
            redisClient[pauseKey(brandToken)] != null
        } catch (e: Exception) {
            logger.warn(
                e,
                "Failed to read inventory sync pause; syncing brand",
                mapOf(LogMetadataKeys.BRAND_TOKEN to brandToken.id),
            )
            false
        }
    }

    private fun pauseKey(brandToken: Token<BRAND>): RedisKey {
        return RedisStringKey("fulfillment-inventory-sync-paused:${brandToken.id}")
    }
}
