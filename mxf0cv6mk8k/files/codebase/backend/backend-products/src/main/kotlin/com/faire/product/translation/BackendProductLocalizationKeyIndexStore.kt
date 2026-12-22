package com.faire.product.translation

import com.faire.common.Token
import com.faire.core.cache.CacheCompression
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.encode.CacheCompressionFormatId
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocalizationKeyIndexEntries
import com.faire.localization.LocalizationKeyIndexStore
import com.faire.product.ProductLocalizationKeyIndex
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val PRODUCT_LOCALIZATION_KEY_INDEX_CACHE_NAME = "backend-product-localization-key-index"

/**
 * Caches the localization key index entries of monolith products in Redis, keyed by product token, and reads them as
 * [ProductLocalizationKeyIndex]es. Entries are never invalidated: the adapter rebuilds and replaces an entry when a
 * product read misses on it, and entries expire only to shed products that are no longer read.
 */
@Singleton
internal class BackendProductLocalizationKeyIndexStore @Inject constructor(
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) : LocalizationKeyIndexStore<ProductLocalizationKeyIndex> {
    private val cache = redisOnlyCacheProvider.getRedisCache<String, LocalizationKeyIndexEntries>(
        cacheName = PRODUCT_LOCALIZATION_KEY_INDEX_CACHE_NAME,
        expireMillis = Duration.ofDays(7L).toMillis(),
        valueTypeLiteral = typeLiteral<LocalizationKeyIndexEntries>(),
        compression = CacheCompression.Prefer(CacheCompressionFormatId.LZ4),
        productArea = ProductArea.TRANSLATIONS,
    )

    override fun isEnabled(): Boolean = true

    override fun getAll(rootTokens: Collection<Token<*>>): Map<Token<*>, ProductLocalizationKeyIndex> {
        if (rootTokens.isEmpty()) return mapOf()
        val rootTokensById = rootTokens.associateBy { it.id }
        return cache.mget(rootTokensById.keys)
            .mapNotNull { keyValue ->
                val entries = keyValue.value ?: return@mapNotNull null
                val rootToken = rootTokensById.getValue(keyValue.key)
                rootToken to create(rootToken, entries)
            }
            .toMap()
    }

    override fun putAll(indexes: Map<Token<*>, ProductLocalizationKeyIndex>) {
        if (indexes.isEmpty()) return
        cache.setAsync(cacheEntriesOf(indexes))
    }

    /** [putAll], but returns only once Redis has acknowledged the write, so a bulk writer moves at Redis's pace. */
    fun putAllBlocking(indexes: Map<out Token<*>, ProductLocalizationKeyIndex>) {
        if (indexes.isEmpty()) return
        cache.set(cacheEntriesOf(indexes))
    }

    override fun create(rootToken: Token<*>, entries: LocalizationKeyIndexEntries): ProductLocalizationKeyIndex {
        return ProductLocalizationKeyIndex(rootToken = rootToken, entries = entries)
    }

    private fun cacheEntriesOf(
        indexes: Map<out Token<*>, ProductLocalizationKeyIndex>,
    ): Map<String, LocalizationKeyIndexEntries> {
        return indexes.entries.associate { (rootToken, index) -> rootToken.id to index.entries }
    }
}
