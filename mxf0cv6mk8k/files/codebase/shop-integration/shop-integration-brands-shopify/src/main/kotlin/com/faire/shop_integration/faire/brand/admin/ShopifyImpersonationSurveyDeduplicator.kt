package com.faire.shop_integration.faire.brand.admin

import com.faire.persistence.redis.RedisClient
import com.faire.persistence.redis.key.RedisStringKey
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val KEY_PREFIX = "shopify-impersonation:dx-survey-sent"
private val CLAIM_TTL = Duration.ofDays(1)

/**
 * One DX survey event per session. A claim is released when the event could not be sent, so the next END for the same
 * `sid` (the unload beacon after a failed explicit END) can still deliver it.
 */
internal interface ShopifyImpersonationSurveyDeduplicator {
    fun tryClaim(sid: String): Boolean

    fun release(sid: String)
}

@Singleton
internal class RedisShopifyImpersonationSurveyDeduplicator @Inject constructor(
    private val redisClient: RedisClient,
) : ShopifyImpersonationSurveyDeduplicator {
    override fun tryClaim(sid: String): Boolean {
        return redisClient.setIfNotPresent(key(sid), "", CLAIM_TTL.toMillis())
    }

    override fun release(sid: String) {
        redisClient.delete(key(sid))
    }

    private fun key(sid: String): RedisStringKey = RedisStringKey("$KEY_PREFIX:$sid")
}
