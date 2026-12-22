package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.mapToSet
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutServiceSetting.ENABLE_BRAND_CATNAV_NODE_IMAGES
import com.faire.layout.brand_page.BrandCatnavNodeImageDynamoBackedDataProvider.Key
import com.faire.layout.persistence.LayoutImageQueries
import com.faire.persistence.Transactor
import com.faire.proto.data.Image
import com.faire.settings.Settings
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.BRAND_PAGE)

/**
 * Resolves the brand-catnav node images: reads the precomputed image tokens from the
 * [BrandCatnavNodeImageDynamoBackedDataProvider] dataset, falls back to the per-brand default set when a node has
 * no row, and resolves tokens to wire [Image]s via [LayoutImageQueries] (`DbLayoutImage` PK is the token) cached
 * by token. Image lookups never block or fail the catnav response — any error yields no images.
 */
@Singleton
internal class BrandCatnavNodeImageFetcher @Inject constructor(
    private val imageDataProvider: BrandCatnavNodeImageDynamoBackedDataProvider,
    private val transactor: Transactor,
    private val settings: Settings,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {
    // Resolved wire images keyed by image token, shared across brands/requests so warm reads do no SQL.
    // Redis-only (no in-process layer): the value is a tiny Image proto (cheap to deserialize) and the
    // token keyspace is large, so an in-heap Caffeine layer would churn and add heap for little gain.
    private val imagesByToken = redisOnlyCacheProvider.getRedisLoadingCache(
        cacheName = "BrandCatnavNodeImageFetcher.imagesByToken",
        expireAfter = Duration.ofHours(24),
        valueTypeLiteral = object : TypeLiteral<Image>() {},
        loader = ::loadImagesByToken,
        cacheSerializationPerformance = CacheSerializationPerformance.V2,
        productArea = ProductArea.BRAND_PAGE,
    )

    fun getNodeImages(brandToken: Token<BRAND>, nodeFilterKeys: Collection<String>): Map<String, Image> {
        if (nodeFilterKeys.isEmpty() || !settings.get(ENABLE_BRAND_CATNAV_NODE_IMAGES)) return mapOf()
        return try {
            resolveNodeImages(brandToken, nodeFilterKeys)
        } catch (e: Exception) {
            logger.warn(throwable = e, message = "Failed to fetch brand catnav node images; rendering without them.")
            mapOf()
        }
    }

    private fun resolveNodeImages(brandToken: Token<BRAND>, nodeFilterKeys: Collection<String>): Map<String, Image> {
        val skByFilterKey = nodeFilterKeys.associateWith { BrandCatnavNodeImageKeys.skForFilterKey(it) }
        val tokenListsByKey = imageDataProvider.get(
            skByFilterKey.values.filter { BrandCatnavNodeImageKeys.isStorableSk(it) }.mapToSet { Key(brandToken, it) } +
                Key(brandToken, BrandCatnavNodeImageKeys.BRAND_DEFAULT_SK),
        )
        val fallbackTokens = tokenListsByKey[Key(brandToken, BrandCatnavNodeImageKeys.BRAND_DEFAULT_SK)] ?: listOf()

        // Each node uses its own precomputed image; otherwise a deterministic brand-default by hashing the sk.
        val tokenByFilterKey = skByFilterKey.mapNotNull { (filterKey, sk) ->
            val token = tokenListsByKey[Key(brandToken, sk)]?.firstOrNull()
                ?: fallbackTokens.elementAtOrNull(fallbackIndex(sk, fallbackTokens.size))
            token?.let { filterKey to it }
        }.toMap()

        val resolved = resolveImages(tokenByFilterKey.values.toSet())
        return tokenByFilterKey.mapNotNull { (filterKey, token) -> resolved[token]?.let { filterKey to it } }.toMap()
    }

    private fun fallbackIndex(sk: String, fallbackCount: Int): Int =
        if (fallbackCount <= 0) 0 else Math.floorMod(sk.hashCode(), fallbackCount)

    private fun resolveImages(imageTokens: Set<Token<IMAGE>>): Map<Token<IMAGE>, Image> {
        if (imageTokens.isEmpty()) return mapOf()
        return imagesByToken.getAll(imageTokens.toList())
    }

    private fun loadImagesByToken(tokens: Set<Token<IMAGE>>): Map<Token<IMAGE>, Image> {
        return transactor.callReplicaReadOnly { session ->
            LayoutImageQueries.findByTokens(session, tokens.toList()).associate { it.token to it.toWire() }
        }
    }
}
