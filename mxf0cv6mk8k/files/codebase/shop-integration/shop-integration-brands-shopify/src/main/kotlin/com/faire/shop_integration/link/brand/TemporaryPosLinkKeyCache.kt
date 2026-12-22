package com.faire.shop_integration.link.brand

import com.faire.common.SecureRandomString
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.TEMPORARY_POS_LINK_KEY_EXPIRATION_MINUTES
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val TEMPORARY_POS_LINK_CACHE = "TemporaryPosLinkCache"
private const val TEMPORARY_POS_LINK_KEY_LENGTH = 10

@Singleton
internal class TemporaryPosLinkKeyCache @Inject internal constructor(
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
    settings: Settings,
) {
    private val expirationMinutes = settings.get(TEMPORARY_POS_LINK_KEY_EXPIRATION_MINUTES)
    private val cache = redisOnlyCacheProvider.getRedisCache<String, Token<RETAILER_POS_LINK>>(
        cacheName = TEMPORARY_POS_LINK_CACHE,
        expireMillis = Duration.ofMinutes(expirationMinutes).toMillis(),
        valueTypeLiteral = typeLiteral(),
        productArea = ProductArea.BRAND_SHOPIFY_SETUP,
    )

    fun readCacheValue(temporaryPosLinkKey: String): Token<RETAILER_POS_LINK>? {
        return cache.get(temporaryPosLinkKey).value
    }

    fun generateTemporaryPosLinkKey(
        posLinkToken: Token<RETAILER_POS_LINK>,
    ): String {
        val temporaryPosLinkKey = TEMPORARY_POS_LINK_KEY_PREFIX + SecureRandomString.random(TEMPORARY_POS_LINK_KEY_LENGTH)
        cache.set(
            key = temporaryPosLinkKey,
            value = posLinkToken,
        )
        return temporaryPosLinkKey
    }

    companion object {
        const val TEMPORARY_POS_LINK_KEY_PREFIX = "tempPosKey_"
    }
}
