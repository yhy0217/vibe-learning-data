package com.faire.brand.promos

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.session.UserSessionLocation
import com.faire.core.session.getOrDefault
import com.faire.layout.persistence.DbBrandPromoCollection.Companion.getBrandPromoCollectionByTokens
import com.faire.proto.data.BrandPromo
import com.faire.proto.geo.GeoConstraint
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
internal class LayoutProductBrandPromoFetcherDataLoader @Inject constructor(
    private val brandPromoCollectionFilter: BrandPromoCollectionFilter,
    private val brandPromoCollectionFilteringServiceDataLoader: BrandPromoCollectionFilteringService.DataLoader,
    private val promotionalEventFilterCriteriaProvider: PromotionalEventFilterCriteriaProvider,
    private val userSessionLocationProvider: ActionScoped<UserSessionLocation>,
    private val wireCache: WireCache,
) : ProductBrandPromoFetcher.DataLoader {
    override fun findAndFilterPromoCollectionsForRetailer(
        retailerToken: Token<RETAILER>?,
        productTokens: Set<Token<PRODUCT>>,
        brandPromoCollectionTokens: Set<Token<BRAND_PROMO_COLLECTION>>,
    ): Map<Token<PRODUCT>, BrandPromo> {
        if (productTokens.isEmpty() || brandPromoCollectionTokens.isEmpty()) return mapOf()

        val promoCollectionsByToken = wireCache.getBrandPromoCollectionByTokens(brandPromoCollectionTokens)
        val candidateCollections = brandPromoCollectionTokens.asSequence()
            .mapNotNull { promoCollectionsByToken[it] }
            .filter { collection ->
                collection.promos.any { it.productToken?.toToken() in productTokens }
            }
            .toList()
        if (candidateCollections.isEmpty()) return mapOf()

        val promoEventFilterCriteria = promotionalEventFilterCriteriaProvider.get()
            ?: PromotionalEventFilterCriteria(
                includeInsiderDayPromosIfApplicable = false,
            )

        val brandsWithUncanceledOrders = if (retailerToken == null) {
            setOf()
        } else {
            val orderHistoryCollections = candidateCollections.filter {
                BrandPromoRetailerAudienceMatcher.requiresOrderHistory(it.retailerAudience)
            }
            if (orderHistoryCollections.isEmpty()) {
                setOf()
            } else {
                brandPromoCollectionFilteringServiceDataLoader.getBrandsWithUncanceledOrders(
                    brandPromoCollections = orderHistoryCollections,
                    retailerToken = retailerToken,
                )
            }
        }

        val needsTargetedCollectionTokens = retailerToken != null &&
            candidateCollections.any {
                BrandPromoRetailerAudienceMatcher.requiresTargetedCollectionTokens(it.retailerAudience)
            }
        val eligibleTargetedCollectionTokens = if (needsTargetedCollectionTokens) {
            brandPromoCollectionFilteringServiceDataLoader.getEligibleTargetedCollectionTokens(retailerToken)
        } else {
            setOf()
        }

        val geoConstraint = userSessionLocationProvider.getOrDefault().country
            ?.let { GeoConstraint(country = it.iso3166alpha3) }

        val validBrandPromoCollectionTokens =
            brandPromoCollectionFilter.filterEligibleBrandPromoCollectionsForRetailerCriteria(
                retailerToken = retailerToken,
                promoCollections = candidateCollections,
                brandsWithUncancelledOrders = brandsWithUncanceledOrders,
                bestGeoConstraint = geoConstraint,
                promotionalEventFilterCriteria = promoEventFilterCriteria,
                filterIneligibleBrandPromosFromResult = false,
                eligibleTargetedCollectionTokens = eligibleTargetedCollectionTokens,
            ).values.asSequence()
                .flatMap { collections ->
                    collections.asSequence().mapNotNull { it.token?.toToken<BRAND_PROMO_COLLECTION>() }
                }
                .toSet()

        val promosByProduct = candidateCollections.asSequence()
            .filter { it.token?.toToken<BRAND_PROMO_COLLECTION>() in validBrandPromoCollectionTokens }
            .flatMap { collection ->
                collection.promos.asSequence()
                    .mapNotNull { promo ->
                        val productToken = promo.productToken?.toToken<PRODUCT>()
                            ?.takeIf { it in productTokens }
                            ?: return@mapNotNull null
                        productToken to Pair(promo, collection.retailerAudience)
                    }
            }
            .groupBy({ it.first }, { it.second })

        return ProductPromoResolver.resolvePromosByProduct(promosByProduct)
    }
}
