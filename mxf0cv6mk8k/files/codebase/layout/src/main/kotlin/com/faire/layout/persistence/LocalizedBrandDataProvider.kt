package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.cache.CacheCompression
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.LoadingCacheClient
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.encode.CacheCompressionFormatId
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val IN_CLAUSE_CHUNK_SIZE = 2000

@Singleton
@TagProductArea(ProductArea.LAYOUT_SERVICE)
class LocalizedBrandDataProvider @Inject internal constructor(
    private val transactor: Transactor,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {
    private val cache: LoadingCacheClient<LocalizedDescriptionKey, LocalizedDescription> =
        redisOnlyCacheProvider.getRedisLoadingCache(
            cacheName = "LocalizedBrandDescriptionCache",
            expireAfter = Duration.ofDays(1),
            valueTypeLiteral = typeLiteral<LocalizedDescription>(),
            loader = { keys -> loadFromPrimary(keys) },
            cacheSerializationPerformance = CacheSerializationPerformance.STANDARD,
            compression = CacheCompression.Prefer(CacheCompressionFormatId.ZSTD),
            productArea = ProductArea.LAYOUT_SERVICE,
        )

    fun getLocalizedDescriptions(
        brandTokens: Collection<Token<BRAND>>,
        localeKey: LocaleKey,
    ): Map<Token<BRAND>, String> {
        if (brandTokens.isEmpty()) {
            return mapOf()
        }

        val locales = candidateLocales(localeKey)
        val keysByBrandToken = brandTokens.distinct().associateWith { brandToken ->
            locales.map { LocalizedDescriptionKey(brandToken, it) }
        }
        val descriptionsByKey = cache.getAll(keysByBrandToken.values.flatten())
        return keysByBrandToken.mapNotNull { (brandToken, keys) ->
            keys.firstNotNullOfOrNull { key -> descriptionsByKey[key]?.takeIf { it.hasLocalizedData } }
                ?.description
                ?.let { brandToken to it }
        }.toMap()
    }

    fun invalidate(brandToken: Token<BRAND>, localeKey: LocaleKey) {
        cache.delete(LocalizedDescriptionKey(brandToken, localeKey))
    }

    private fun candidateLocales(localeKey: LocaleKey): List<LocaleKey> {
        val localeKeyToUse = if (localeKey == LocaleKey.GIBBERISH || localeKey == LocaleKey.STRING_ID) {
            LocaleKey.ENGLISH
        } else {
            localeKey
        }
        return listOfNotNull(
            localeKeyToUse,
            localeKeyToUse.broadenKeyScope(),
            LocaleKey.ENGLISH,
            LocaleKey.ENGLISH.broadenKeyScope(),
        ).distinct()
    }

    private fun loadFromPrimary(
        keys: Set<LocalizedDescriptionKey>,
    ): Map<LocalizedDescriptionKey, LocalizedDescription> {
        val localeKeys = keys.mapToSet { it.localeKey }
        val brandTokenChunks = keys.mapToSet { it.brandToken }.chunked(IN_CLAUSE_CHUNK_SIZE)
        val descriptionsByKey = transactor.callPrimaryReadOnly { session ->
            brandTokenChunks.flatMap { brandTokenChunk ->
                session.createYawnCriteria(DbBrand_DbLocalizedDataTable) { localizedData ->
                    addIn(localizedData.cid.brandToken, brandTokenChunk)
                    addIn(localizedData.cid.localeId, localeKeys)
                }.list().map { LocalizedDescriptionKey(it.cid.brandToken, it.cid.localeId) to it.description }
            }
        }.toMap()

        return keys.associateWith { key ->
            LocalizedDescription(
                hasLocalizedData = key in descriptionsByKey,
                description = descriptionsByKey[key],
            )
        }
    }

    private data class LocalizedDescriptionKey(
        val brandToken: Token<BRAND>,
        val localeKey: LocaleKey,
    )

    private data class LocalizedDescription(
        val hasLocalizedData: Boolean,
        val description: String?,
    )
}
