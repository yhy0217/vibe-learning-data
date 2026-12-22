package com.faire.promotional_events

import com.faire.brand.promos.NextOrActivePromotionalEventFetcher
import com.faire.brand.promos.isDiscountMatchEnabled
import com.faire.carts.actions.PromoHighlighter
import com.faire.carts.persistence.DbBrandPromoCollectionTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.applyIf
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineConfigOverride
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.BrandPromoCollection
import com.github.benmanes.caffeine.cache.LoadingCache
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
internal class CartsPromoHighlighterDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val nextOrActivePromotionalEventFetcher: NextOrActivePromotionalEventFetcher,
    caffeineProvider: CaffeineProvider,
) : PromoHighlighter.DataLoader {
    private val promoBrandTokensCache: LoadingCache<PromotionalEventType, Set<Token<BRAND>>> =
        caffeineProvider.getWithRedisCaching(
            expireAfter = Duration.ofMinutes(10L),
            cacheName = "CartsPromoHighlighterDataLoader.promoBrandTokensCache",
            valueTypeLiteral = typeLiteral(),
            batchLoadFunction = CaffeineProvider.toBatchFunction { loadBrandPromoCollectionsTokens(it) },
            maximumSize = CaffeineProvider.DEFAULT_MAX_SIZE,
            // As long as we only run one PromotionalEventType at a time, this is okay to keep
            configOverride = CaffeineConfigOverride(refreshAfter = Duration.ofMinutes(5L)),
            serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.BRAND_PROMOS,
        )

    override fun getBrandTokensForEvent(promotionalEventType: PromotionalEventType): Set<Token<BRAND>> {
        return promoBrandTokensCache.get(promotionalEventType) ?: setOf()
    }

    private fun loadBrandPromoCollectionsTokens(promotionalEventType: PromotionalEventType): Set<Token<BRAND>> {
        val promoEvent = nextOrActivePromotionalEventFetcher.getByType(promotionalEventType).promotionalEvent
        val eventType = promoEvent?.type ?: return setOf()

        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbBrandPromoCollectionTable) { collection ->
                val brands = join(collection.brand)
                addEq(brands.active, true)
                addEq(collection.type, BrandPromoCollection.Type.TIERED)
                addEq(collection.program, BrandPromoCollection.Program.BRAND_PROMOTION)
                addIn(collection.state, listOf(BrandPromoCollection.State.ACTIVE, BrandPromoCollection.State.PENDING))
                addEq(collection.promotionalEventType, promotionalEventType)
                applyIf(eventType.isDiscountMatchEnabled) {
                    val brandPromos = join(collection.brandPromos)
                    addIsNotNull(brandPromos.discountBps)
                }
                project(collection.brandToken)
            }.set()
        }
    }
}
