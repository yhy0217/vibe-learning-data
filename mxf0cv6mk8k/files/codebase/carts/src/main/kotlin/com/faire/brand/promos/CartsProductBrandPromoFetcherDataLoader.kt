package com.faire.brand.promos

import com.faire.carts.persistence.DbBrandPromoCollection
import com.faire.carts.persistence.DbBrandPromoCollectionTable
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.CartRetailerLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandPromo
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartsProductBrandPromoFetcherDataLoader @Inject constructor(
    private val wireAdapter: WireAdapter,
    private val transactor: Transactor,
    private val brandPromoCollectionFilteringService: BrandPromoCollectionFilteringService,
    private val cartRetailerLoader: CartRetailerLoader,
) : ProductBrandPromoFetcher.DataLoader {
    override fun findAndFilterPromoCollectionsForRetailer(
        retailerToken: Token<RETAILER>?,
        productTokens: Set<Token<PRODUCT>>,
        brandPromoCollectionTokens: Set<Token<BRAND_PROMO_COLLECTION>>,
    ): Map<Token<PRODUCT>, BrandPromo> {
        val retailer = retailerToken?.let { cartRetailerLoader.loadCartRetailer(it) }

        return transactor.callReplicaReadOnly { session ->
            // We operate on `DbBrandPromoCollection` for filter retailer criteria, so re-fetch them with DbBrandPromos
            val dbBrandPromoCollections = session.createYawnCriteria(DbBrandPromoCollectionTable) { brandPromoCollections ->
                addIn(brandPromoCollections.token, brandPromoCollectionTokens)
                // Eager fetch the brand promos
                join(brandPromoCollections.brandPromos)
            }.list()

            filterNonApplicablePromoCollections(
                session = session,
                retailer = retailer,
                productTokensToQuery = productTokens,
                dbBrandPromoCollections = dbBrandPromoCollections,
            )
        }
    }

    private fun filterNonApplicablePromoCollections(
        session: ReadSession,
        retailer: CartRetailer?,
        productTokensToQuery: Set<Token<PRODUCT>>,
        dbBrandPromoCollections: List<DbBrandPromoCollection>,
    ): Map<Token<PRODUCT>, BrandPromo> {
        val validBrandPromoCollectionTokens = getValidBrandPromoCollectionsForRetailerIfApplicable(
            session = session,
            retailer = retailer,
            dbBrandPromoCollections = dbBrandPromoCollections,
        )

        val validDbCollections = dbBrandPromoCollections.filter { it.token in validBrandPromoCollectionTokens }
        val wiredBrandPromoCollections = wireAdapter.toWire(validDbCollections)

        val audienceByToken = validDbCollections.associate { it.token to it.retailerAudience }
        val promosByProduct = wiredBrandPromoCollections.asSequence()
            .flatMap { collection ->
                val collectionToken = collection.token!!.toToken<BRAND_PROMO_COLLECTION>()
                val audience = audienceByToken[collectionToken]
                collection.promos.asSequence()
                    .filter { it.productToken?.toToken() in productTokensToQuery }
                    .map { promo -> promo.productToken!!.toToken<PRODUCT>() to Pair(promo, audience) }
            }
            .groupBy({ it.first }, { it.second })

        return ProductPromoResolver.resolvePromosByProduct(promosByProduct)
    }

    private fun getValidBrandPromoCollectionsForRetailerIfApplicable(
        session: ReadSession,
        retailer: CartRetailer?,
        dbBrandPromoCollections: List<DbBrandPromoCollection>,
    ): Set<Token<BRAND_PROMO_COLLECTION>> {
        if (dbBrandPromoCollections.isEmpty()) return setOf()

        val validBrandPromoCollectionsByBrand = brandPromoCollectionFilteringService
            .filterEligibleBrandPromoCollectionsForRetailer(
                retailer = retailer?.toBrandPromoCollectionFilteringServiceRetailer(),
                brandPromoCollections = wireAdapter.toWire(dbBrandPromoCollections),
            )

        return validBrandPromoCollectionsByBrand.values.asSequence()
            .flatMap { collections -> collections.asSequence().mapNotNull { it.token?.toToken<BRAND_PROMO_COLLECTION>() } }
            .toSet()
    }
}
