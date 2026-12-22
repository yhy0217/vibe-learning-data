package com.faire.promotional_events

import com.faire.brand.promos.CoreBrandPromoSetting.USE_2LAYER_EVENT_BRAND_PROMO_CACHE_CHUNK_SIZE_220715
import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.NullablePromotionalEvent
import com.faire.brand.promos.PromotionalEventCatalogBrandPromoCollectionCache
import com.faire.brand.promos.isDiscountMatchEnabled
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.associateFilterNotNullValues
import com.faire.common.mapNotNullToSet
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.WireCache
import com.faire.core.cache.getAllChunked
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandPromoCollection.Companion.getBrandPromoCollectionByTokens
import com.faire.layout.persistence.DbBrandPromoCollectionTable
import com.faire.localization.LocaleAgnosticCacheKey
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.BrandPromoCollection.State.ACTIVE
import com.faire.proto.data.BrandPromoCollection.State.PENDING
import com.faire.settings.Settings
import com.faire.yawn.project.YawnProjection
import com.github.benmanes.caffeine.cache.LoadingCache
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val BRAND_PROMO_COLLECTION_CACHE_SIZE = 35_000L

@Singleton
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class LayoutPromotionalEventCatalogBrandPromoCollectionCache @Inject constructor(
    private val transactor: Transactor,
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
    private val settings: Settings,
    caffeineProvider: CaffeineProvider,
    private val wireCache: WireCache,
) : PromotionalEventCatalogBrandPromoCollectionCache {
    override fun getForBrands(
        brandTokens: Set<Token<BRAND>>,
        promotionalEventType: PromotionalEventType,
    ): Map<Token<BRAND>, BrandPromoCollection> {
        val parentCacheKey = getCacheKeyForCurrentUser(promotionalEventType)
        return promoCollectionsTokenByBrandCache.getAll(
            brandTokens.map { PromoCollectionsTokenByBrandCacheKey(parentCacheKey, it, promotionalEventType) },
        ).mapKeys { (cacheKey, _) -> cacheKey.brandToken }
    }

    override fun getForBrand(
        brandToken: Token<BRAND>,
        promotionalEventType: PromotionalEventType,
    ): BrandPromoCollection? {
        return getForBrands(setOf(brandToken), promotionalEventType)[brandToken]
    }

    override fun getAll(promotionalEventType: PromotionalEventType): Map<Token<BRAND>, BrandPromoCollection>? {
        val chunkSize = settings.get(USE_2LAYER_EVENT_BRAND_PROMO_CACHE_CHUNK_SIZE_220715)
        val cacheKey = getCacheKeyForCurrentUser(promotionalEventType)
        val promoTokenWrappers = promoCollectionsTokensCache[cacheKey] ?: return null
        val promoCollectionTokens = promoTokenWrappers.mapToSet { it.promoCollectionToken }
        val cacheKeys = promoCollectionTokens.mapToSet { PromoCollectionsByTokenCacheKey(cacheKey, it) }
        return promoCollectionsByTokenCache.getAllChunked(cacheKeys, chunkSize)
            .associate { (_, promoCollection) -> promoCollection.brandToken!!.toToken<BRAND>() to promoCollection }
    }

    override fun getAllBrandTokens(promotionalEventType: PromotionalEventType): Set<Token<BRAND>>? {
        val cacheKey = getCacheKeyForCurrentUser(promotionalEventType)
        val promoTokenWrappers = promoCollectionsTokensCache[cacheKey] ?: return null
        return promoTokenWrappers.mapToSet { it.brandToken }
    }

    /**
     * Use this cache as the "mother" cache i.e the source of truth of what promo collections are available within
     * the system so all caches will have an (eventually) singular view of the system
     */
    private data class PromoCollectionsCacheKey(
        val promotionalEvent: NullablePromotionalEvent.PromotionalEvent?,
    )

    private val promoCollectionsTokensCache: LoadingCache<PromoCollectionsCacheKey, List<PromoCollectionTokenWrapper>> =
        caffeineProvider.getWithRedisCaching(
            expireAfter = Duration.ofMinutes(10L),
            cacheName = "LayoutPromotionalEventBrandPromoCollectionCache.promoCollectionsTokensCache",
            valueTypeLiteral = typeLiteral(),
            batchLoadFunction = CaffeineProvider.Companion.toBatchFunction { loadBrandPromoCollectionsTokens(it) },
            maximumSize = CaffeineProvider.Companion.DEFAULT_MAX_SIZE,
            serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.BRAND_PROMOS,
        )

    private data class PromoCollectionsByTokenCacheKey(
        val parentCacheKey: PromoCollectionsCacheKey,
        val brandPromoCollectionToken: Token<BRAND_PROMO_COLLECTION>,
    ) : LocaleAgnosticCacheKey

    private val promoCollectionsByTokenCache: LoadingCache<PromoCollectionsByTokenCacheKey, BrandPromoCollection> =
        caffeineProvider.getWithRedisCaching(
            expireAfter = Duration.ofMinutes(10L),
            cacheName = "LayoutPromotionalEventBrandPromoCollectionCache.promoCollectionsByTokenCache",
            valueTypeLiteral = typeLiteral(),
            batchLoadFunction = ::loadBrandPromoCollectionsByTokens,
            maximumSize = BRAND_PROMO_COLLECTION_CACHE_SIZE,
            serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.BRAND_PROMOS,
        )

    /**
     * Cache of brand tokens to brand promo collection for each promotional event
     */
    private val promoCollectionsTokenByBrandCache:
        LoadingCache<PromoCollectionsTokenByBrandCacheKey, BrandPromoCollection> =
        caffeineProvider.getWithRedisCaching(
            expireAfter = Duration.ofMinutes(10L),
            cacheName = "LayoutPromotionalEventBrandPromoCollectionCache.promoCollectionsTokenByBrandCache",
            valueTypeLiteral = typeLiteral(),
            batchLoadFunction = ::loadBrandPromoCollectionsTokensByBrand,
            maximumSize = BRAND_PROMO_COLLECTION_CACHE_SIZE,
            serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.BRAND_PROMOS,
        )

    private fun loadBrandPromoCollectionsTokens(
        cacheKey: PromoCollectionsCacheKey,
    ): List<PromoCollectionTokenWrapper> {
        val promoEvent = cacheKey.promotionalEvent
        val eventType = promoEvent?.type ?: return listOf()

        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandPromoCollectionTable) { brandPromoCollection ->
                val brands = join(brandPromoCollection.brand)
                addEq(brands.active, true)
                addEq(brandPromoCollection.type, BrandPromoCollection.Type.TIERED)
                addEq(brandPromoCollection.program, BrandPromoCollection.Program.BRAND_PROMOTION)
                addIn(brandPromoCollection.state, listOf(ACTIVE, PENDING))
                addEq(brandPromoCollection.promotionalEventType, eventType)
                if (eventType.isDiscountMatchEnabled) {
                    val brandPromos = join(brandPromoCollection.brandPromos)
                    addIsNotNull(brandPromos.discountBps)
                }

                project(
                    LayoutPromotionalEventCatalogBrandPromoCollectionCache_PromoCollectionTokenWrapperProjection.create(
                        brands.token,
                        brandPromoCollection.token,
                    ),
                )
            }.list()
        }
    }

    private fun loadBrandPromoCollectionsByTokens(
        cacheKeys: Set<PromoCollectionsByTokenCacheKey>,
    ): Map<PromoCollectionsByTokenCacheKey, BrandPromoCollection> {
        val promoCollectionsByToken = wireCache.getBrandPromoCollectionByTokens(
            cacheKeys.map { it.brandPromoCollectionToken },
        )

        return cacheKeys.associateFilterNotNullValues { it to promoCollectionsByToken[it.brandPromoCollectionToken] }
    }

    private fun loadBrandPromoCollectionsTokensByBrand(
        keys: Set<PromoCollectionsTokenByBrandCacheKey>,
    ): Map<PromoCollectionsTokenByBrandCacheKey, BrandPromoCollection> {
        // we assume that there is only one user across the keys
        // TODO: Fix this assumption. It's incorrect.
        val parentCacheKey = keys.first().parentCacheKey

        val promoCollectionTokenWrappers = promoCollectionsTokensCache[parentCacheKey] ?: return mapOf()

        val promoCollectionTokenWrappersByBrand = promoCollectionTokenWrappers.associateBy { it.brandToken }
        val promoCollectionCacheKeys = keys.mapNotNullToSet { cacheKey ->
            val token = promoCollectionTokenWrappersByBrand[cacheKey.brandToken]?.promoCollectionToken
                ?: return@mapNotNullToSet null
            PromoCollectionsByTokenCacheKey(parentCacheKey, token)
        }

        val promos = promoCollectionsByTokenCache.getAll(promoCollectionCacheKeys).values.associateBy {
            it.brandToken!!.toToken<BRAND>() to it.promotionalEventType!!
        }

        return keys.associateFilterNotNullValues { it to promos[it.brandToken to it.promotionalEventType] }
    }

    private fun getCacheKeyForCurrentUser(promotionalEventType: PromotionalEventType): PromoCollectionsCacheKey {
        val identifier = nextOrActivePromotionalEventFetcher.sessionIdentifier()
        val promoEvent = nextOrActivePromotionalEventFetcher.getByType(
            promotionalEventType,
            identifier = identifier,
        ).promotionalEvent

        return PromoCollectionsCacheKey(promoEvent)
    }

    @YawnProjection
    data class PromoCollectionTokenWrapper(
        val brandToken: Token<BRAND>,
        val promoCollectionToken: Token<BRAND_PROMO_COLLECTION>,
    )

    private data class PromoCollectionsTokenByBrandCacheKey(
        val parentCacheKey: PromoCollectionsCacheKey,
        val brandToken: Token<BRAND>,
        val promotionalEventType: PromotionalEventType,
    ) : LocaleAgnosticCacheKey
}
