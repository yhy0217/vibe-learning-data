package com.faire.brand.promos

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.protos.deactivatedStates
import com.faire.core.protos.filterEndsAfter
import com.faire.layout.persistence.DbBrandPromoCollection
import com.faire.layout.persistence.DbBrandPromoCollection.Companion.getBrandPromoCollectionByTokens
import com.faire.layout.persistence.DbBrandPromoCollectionTable
import com.faire.layout.persistence.DbRetailer.Companion.getRetailer
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandPromoCollection
import com.faire.yawn.query.YawnQueryOrder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private const val READ_BATCH_SIZE = 1000

@Singleton
internal class LayoutBrandPromoCollectionFetcherDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val wireCache: WireCache,
    private val activeBrandPromoCollectionTokensCache: LayoutActiveBrandPromoCollectionTokensCache,
) : BrandPromoCollectionFetcher.DataLoader {
    /**
     * Results have no guaranteed order. Per-brand token membership expires after five minutes and loads from primary
     * on a miss. Collection bodies use the wire cache's database fallback; tokens with no backing entity are omitted.
     */
    override fun getActivePromoCollectionsForBrands(
        types: Set<BrandPromoCollection.Type>,
        programs: Set<BrandPromoCollection.Program>,
        minimumEndAt: DateTime,
        brandTokens: Collection<Token<BRAND>>?,
    ): List<BrandPromoCollection> {
        if (brandTokens == null) {
            return transactor.callReplicaReadOnly { session ->
                val dbCollections = getActive(
                    session = session,
                    types = types,
                    programs = programs,
                    minimumEndAt = minimumEndAt,
                )
                wireAdapter.toWire(dbCollections)
            }
        }

        if (types.isEmpty() || programs.isEmpty() || brandTokens.isEmpty()) return listOf()

        val activeBrandPromoCollectionTokens = activeBrandPromoCollectionTokensCache.getForBrands(brandTokens.toSet())
        return wireCache.getBrandPromoCollectionByTokens(activeBrandPromoCollectionTokens).values.filter { collection ->
            ActiveBrandPromoCollectionMatcher.matches(
                collection = collection,
                types = types,
                programs = programs,
                minimumEndAt = minimumEndAt,
            )
        }
    }

    override fun getDeactivatedHonoredCollectionsByTokens(
        tokens: Set<Token<BRAND_PROMO_COLLECTION>>,
        types: Set<BrandPromoCollection.Type>,
        programs: Set<BrandPromoCollection.Program>,
    ): List<BrandPromoCollection> {
        if (tokens.isEmpty() || types.isEmpty() || programs.isEmpty()) return listOf()
        return transactor.callReplicaReadOnly { session ->
            val dbPromoCollections = session.createYawnCriteria(DbBrandPromoCollectionTable) { promoCollections ->
                addIn(promoCollections.token, tokens)
                addIn(promoCollections.state, BrandPromoCollection.State.deactivatedStates)
                addEq(promoCollections.retailerAudience, BrandPromoCollection.RetailerAudience.BRAND_CRM_SEGMENT)
                addIn(promoCollections.type, types)
                addIn(promoCollections.program, programs)
            }.list()
            wireAdapter.toWire(dbPromoCollections)
        }
    }

    override fun getRetailer(retailerToken: Token<RETAILER>): BrandPromoCollectionFilteringServiceRetailer? {
        return wireCache.getRetailer(retailerToken)?.toBrandPromoCollectionFilteringServiceRetailer()
    }

    private fun getActive(
        session: ReadSession,
        types: Set<BrandPromoCollection.Type>,
        programs: Set<BrandPromoCollection.Program>,
        minimumEndAt: DateTime,
    ): List<DbBrandPromoCollection> {
        return session.createYawnCriteria(DbBrandPromoCollectionTable) { promoCollections ->
            val brands = join(promoCollections.brand)
            addEq(brands.active, true)
            addEq(promoCollections.state, BrandPromoCollection.State.ACTIVE)
            addIn(promoCollections.type, types)
            addIn(promoCollections.program, programs)
        }.listBatched(
            batchSize = READ_BATCH_SIZE,
            orders = listOf { YawnQueryOrder.asc(token) },
        ).filterEndsAfter(minimumEndAt = minimumEndAt)
    }
}
