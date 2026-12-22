package com.faire.brand.promos

import com.faire.carts.persistence.CrdbConstants.IN_CLAUSE_CHUNK_SIZE
import com.faire.carts.persistence.CrdbConstants.READ_BATCH_SIZE
import com.faire.carts.persistence.DbBrandPromoCollection
import com.faire.carts.persistence.DbBrandPromoCollectionTable
import com.faire.carts.v2.CartRetailerLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireAdapter
import com.faire.core.protos.deactivatedStates
import com.faire.core.protos.filterEndsAfter
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.common.PromotionalEventType
import com.faire.proto.data.BrandPromoCollection
import com.faire.yawn.query.YawnQueryOrder
import com.faire.yawn.query.YawnRestrictions
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class CartsBrandPromoCollectionFetcherDataLoader @Inject constructor(
    private val cartRetailerLoader: CartRetailerLoader,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val darkReadPendingPromoEventResolver: CartsDarkReadPendingPromoEventResolver,
) : BrandPromoCollectionFetcher.DataLoader {
    override fun getActivePromoCollectionsForBrands(
        types: Set<BrandPromoCollection.Type>,
        programs: Set<BrandPromoCollection.Program>,
        minimumEndAt: DateTime,
        brandTokens: Collection<Token<BRAND>>?,
    ): List<BrandPromoCollection> {
        val pendingPromoEventType = darkReadPendingPromoEventResolver.resolve()
        return transactor.callReplicaReadOnly { session ->
            val dbPromoCollections = if (brandTokens == null) {
                getActive(session, types, programs, minimumEndAt, pendingPromoEventType)
            } else {
                getActiveForBrands(
                    session = session,
                    promoTypes = types,
                    promoPrograms = programs,
                    brandTokens = brandTokens.toSet(),
                    minimumEndAt = minimumEndAt,
                    pendingPromoEventType = pendingPromoEventType,
                )
            }

            wireAdapter.toWire(dbPromoCollections)
                // Dark reads load PENDING market promos only to generate gameday load; drop them so unlaunched
                // promos never leak to users, who can inspect dark-read responses in their browser dev tools.
                .filter { it.state == BrandPromoCollection.State.ACTIVE }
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

    override fun getRetailer(retailerToken: Token<RETAILER>): BrandPromoCollectionFilteringServiceRetailer {
        return cartRetailerLoader.loadCartRetailer(retailerToken)
            .toBrandPromoCollectionFilteringServiceRetailer()
    }

    private fun getActive(
        session: ReadSession,
        types: Set<BrandPromoCollection.Type>,
        programs: Set<BrandPromoCollection.Program>,
        minimumEndAt: DateTime,
        pendingPromoEventType: PromotionalEventType?,
    ): List<DbBrandPromoCollection> {
        return session.createYawnCriteria(DbBrandPromoCollectionTable) { promoCollections ->
            val brands = join(promoCollections.brand)
            addEq(brands.active, true)
            if (pendingPromoEventType == null) {
                addEq(promoCollections.state, BrandPromoCollection.State.ACTIVE)
            } else {
                // Also load PENDING promos for the market event to generate showtime-like load during dark
                // read testing.
                add(
                    YawnRestrictions.or(
                        YawnRestrictions.eq(promoCollections.state, BrandPromoCollection.State.ACTIVE),
                        YawnRestrictions.and(
                            YawnRestrictions.eq(promoCollections.state, BrandPromoCollection.State.PENDING),
                            YawnRestrictions.eq(promoCollections.promotionalEventType, pendingPromoEventType),
                        ),
                    ),
                )
            }
            addIn(promoCollections.type, types)
            addIn(promoCollections.program, programs)
        }.listBatched(
            batchSize = READ_BATCH_SIZE,
            orders = listOf { YawnQueryOrder.asc(token) },
        )
            .filterEndsAfter(minimumEndAt = minimumEndAt)
    }

    @Trace
    private fun getActiveForBrands(
        session: ReadSession,
        promoTypes: Set<BrandPromoCollection.Type>,
        promoPrograms: Set<BrandPromoCollection.Program>,
        brandTokens: Set<Token<BRAND>>,
        minimumEndAt: DateTime,
        pendingPromoEventType: PromotionalEventType?,
    ): List<DbBrandPromoCollection> {
        if (promoTypes.isEmpty() || promoPrograms.isEmpty() || brandTokens.isEmpty()) {
            return listOf()
        }

        return brandTokens.chunked(IN_CLAUSE_CHUNK_SIZE).flatMap { brandTokensChunk ->
            session.createYawnCriteria(DbBrandPromoCollectionTable) { promoCollections ->
                addIn(promoCollections.brandToken, brandTokensChunk)
                if (pendingPromoEventType == null) {
                    addEq(promoCollections.state, BrandPromoCollection.State.ACTIVE)
                } else {
                    add(
                        YawnRestrictions.or(
                            YawnRestrictions.eq(promoCollections.state, BrandPromoCollection.State.ACTIVE),
                            YawnRestrictions.and(
                                YawnRestrictions.eq(promoCollections.state, BrandPromoCollection.State.PENDING),
                                YawnRestrictions.eq(promoCollections.promotionalEventType, pendingPromoEventType),
                            ),
                        ),
                    )
                }
                addIn(promoCollections.type, promoTypes)
                addIn(promoCollections.program, promoPrograms)
            }.list()
                .filterEndsAfter(minimumEndAt = minimumEndAt)
        }
    }
}
