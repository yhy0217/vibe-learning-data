package com.faire.catalogs.bulk_products.service

import com.faire.common.Token
import com.faire.common.TokenType.BULK_PRODUCT_IMPORT_RUN
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.proto.ProductArea
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val UPLOADED_IMAGE_KEYS_CACHE = "UploadedImageKeysCache"
private const val CACHE_EXPIRE_HOURS = 12L

@Singleton
internal class UploadedImageKeysRedisCache @Inject internal constructor(
    private val redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {
    private val cache = lazy {
        redisOnlyCacheProvider.getRedisCache<Token<BULK_PRODUCT_IMPORT_RUN>, Set<String>>(
            cacheName = UPLOADED_IMAGE_KEYS_CACHE,
            expireMillis = Duration.ofHours(CACHE_EXPIRE_HOURS).toMillis(),
            valueTypeLiteral = object : TypeLiteral<Set<String>>() {},
            productArea = ProductArea.BULK_PRODUCT_UPLOAD,
        )
    }

    fun getCacheValue(
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
    ): Set<String>? {
        return cache.value.get(importRunToken).value
    }

    fun setCacheValue(
        importRunToken: Token<BULK_PRODUCT_IMPORT_RUN>,
        imageKeys: Set<String>,
    ) {
        cache.value.set(
            importRunToken,
            imageKeys,
        )
    }
}
