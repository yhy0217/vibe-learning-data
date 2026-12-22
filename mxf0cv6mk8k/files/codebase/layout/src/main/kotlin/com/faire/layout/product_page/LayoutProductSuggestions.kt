package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.getDateTime
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.inference.features.NonFeatureTypes
import com.faire.inference.features.StreamingFeatureStore
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.persistence.BrandOrderQueries
import com.faire.layout.persistence.BrandRelationshipQueries
import com.faire.layout.persistence.RetailerBoardQueries
import com.faire.layout.recommendations.recentlyViewedProductTokens
import com.faire.layout.withActiveOptionsOnly
import com.faire.persistence.Transactor
import com.faire.product.ProductRecommendationHelper.ProductsAndBrands
import com.faire.product.RestrictedAlcoholTaxonomyTypeFetcher
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import com.faire.recommendations.RecommenderRetailer
import com.faire.retailers.pre_signup_activities.RetailerPreSignUpActivity
import com.faire.retailers.pre_signup_activities.RetailerPreSignupActivitiesService
import com.github.benmanes.caffeine.cache.LoadingCache
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Duration

private const val RECENTLY_VIEWED_LOOKBACK_DAYS = 30

@Singleton
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class LayoutProductSuggestions @Inject constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val transactor: Transactor,
    private val restrictedAlcoholTaxonomyTypeFetcher: RestrictedAlcoholTaxonomyTypeFetcher,
    private val clock: Clock,
    private val caffeineProvider: CaffeineProvider,
    private val retailerPreSignupActivitiesService: RetailerPreSignupActivitiesService,
    private val streamingFeatureStore: StreamingFeatureStore,
) {
    private val retailerRecentlyEngagedProductsCache:
        LoadingCache<RetailerRecentlyEngagedProductCacheKey, List<Token<PRODUCT>>> =
        caffeineProvider.getWithRedisCaching(
            expireAfter = Duration.ofHours(1),
            cacheName = "ProductSuggestions.retailerRecentlyEngagedProductsCache",
            valueTypeLiteral = object : TypeLiteral<List<Token<PRODUCT>>>() {},
            batchLoadFunction = { mapOf() },
            maximumSize = CaffeineProvider.DEFAULT_MAX_SIZE,
            serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.RECOMMENDATIONS_INFRASTRUCTURE,
        )

    fun recentlyViewedProductsAndBrands(
        retailerToken: Token<RETAILER>,
        excludedProductToken: Token<PRODUCT>?,
        excludedProductBrandToken: Token<BRAND>?,
        numResults: Long,
    ): ProductsAndBrands {
        val lookBackStartAt = clock.currentDateTime().minusDays(RECENTLY_VIEWED_LOOKBACK_DAYS)

        val tokens = fetchRecentlyViewedOrNullIfFaireDirect(
            retailerToken = retailerToken,
            excludedProductToken = excludedProductToken,
            excludedProductBrandToken = excludedProductBrandToken,
            numResults = numResults,
            lookBackStartAt = lookBackStartAt,
        )?.viewedEntries?.map { it.key } ?: return ProductsAndBrands(products = listOf(), brandsByToken = mapOf())

        val products = layoutEntitiesProvider.getLayoutProductsByToken(tokens).values.map { it.withActiveOptionsOnly() }

        return ProductsAndBrands(
            products = products,
            brandsByToken = buildBrandMap(products),
        )
    }

    fun recentlyEngagedProducts(
        retailer: RecommenderRetailer,
        lookBackDays: Int,
        maxResultsFromEachSource: Int,
        retailerPreSignUpActivity: RetailerPreSignUpActivity?,
    ): List<Token<PRODUCT>> {
        val cacheKey = RetailerRecentlyEngagedProductCacheKey(
            retailer.token,
            lookBackDays,
            maxResultsFromEachSource,
        )
        val cachedRecentlyEngagedProductTokens = retailerRecentlyEngagedProductsCache.getIfPresent(cacheKey)
        if (!cachedRecentlyEngagedProductTokens.isNullOrEmpty()) {
            val loggedOutSignalProductTokens = retailerPreSignUpActivity?.let { retailerPreSignupActivity ->
                retailerPreSignupActivitiesService
                    .fetchLoggedOutSignalProducts(retailerPreSignupActivity, lookBackDays)
                    .take(maxResultsFromEachSource)
            } ?: listOf()
            return (cachedRecentlyEngagedProductTokens + loggedOutSignalProductTokens).distinct()
        }
        val lookBackStartAt = clock.currentDateTime().minusDays(lookBackDays)
        val retailerToken = retailer.token
        val restrictedAlcoholTypeTokens = restrictedAlcoholTaxonomyTypeFetcher.getRestrictedTaxonomyTypesForRetailer(
            retailerToken,
        )
        val streamingCartedEntries = streamingFeatureStore.getNonFeature(
            nonFeatureType = NonFeatureTypes.CartedProducts,
            identifier = retailerToken.id,
        )?.cartedProducts
            ?.mapNotNull { cartedProduct ->
                cartedProduct.timestamp?.getDateTime()
                    ?.takeIf { it.isAfter(lookBackStartAt) }
                    ?.let { timestamp -> cartedProduct.product.productToken.toToken<PRODUCT>() to timestamp }
            }
            ?.take(maxResultsFromEachSource)
            ?.toMap()
            ?.entries ?: setOf()

        val recentlyEngagedProductsEntries = transactor.callReplicaReadOnly { session ->
            session.recentlyViewedProductTokens(
                retailerToken = retailerToken,
                lookBackStartAt = lookBackStartAt,
                excludedTaxonomyTypeTokens = restrictedAlcoholTypeTokens,
                maxResults = maxResultsFromEachSource,
            ).associate { it.productToken to it.visitedAt }.entries +
                BrandOrderQueries.recentRetailerProductsOrders(
                    session,
                    retailerToken,
                    maxResults = maxResultsFromEachSource,
                    orderedAfter = lookBackStartAt,
                ).entries +
                RetailerBoardQueries.recentlyFavoritedProducts(
                    session,
                    retailerToken,
                    maxResults = maxResultsFromEachSource,
                    favoritedAfter = lookBackStartAt,
                ).entries
        } + streamingCartedEntries

        val resultRecentlyEngagedProductTokens = recentlyEngagedProductsEntries
            .asSequence()
            .sortedByDescending { it.value }
            .map { it.key }
            .distinct()
            .toList()
        retailerRecentlyEngagedProductsCache.put(cacheKey, resultRecentlyEngagedProductTokens)

        val loggedOutSignalProductTokens = retailerPreSignUpActivity?.let { retailerPreSignupActivity ->
            retailerPreSignupActivitiesService
                .fetchLoggedOutSignalProducts(retailerPreSignupActivity, lookBackDays)
                .take(maxResultsFromEachSource)
        } ?: listOf()
        return (resultRecentlyEngagedProductTokens + loggedOutSignalProductTokens).distinct()
    }

    private fun buildBrandMap(products: List<LayoutProduct>): Map<Token<BRAND>, LayoutBrand> {
        val brandTokens = products.mapToSet { it.brandToken!!.toToken<BRAND>() }
        return layoutEntitiesProvider.getLayoutBrandsByToken(brandTokens)
    }

    private fun hasAnyFaireDirectRelationshipsForRetailer(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): Boolean {
        return transactor.callReplicaReadOnly { session ->
            BrandRelationshipQueries.hasAnyFaireDirectRelationshipsForRetailer(
                session,
                retailerToken = retailerToken,
                brandToken = brandToken,
            )
        }
    }

    private fun fetchRecentlyViewedOrNullIfFaireDirect(
        retailerToken: Token<RETAILER>,
        excludedProductToken: Token<PRODUCT>?,
        excludedProductBrandToken: Token<BRAND>?,
        numResults: Long,
        lookBackStartAt: DateTime,
    ): RecentlyViewedQueryResult? {
        // Returns null when the retailer has a FaireDirect relationship with the excluded brand, as we don't show other brands in a FD PDP
        if (excludedProductToken != null &&
            hasAnyFaireDirectRelationshipsForRetailer(
                retailerToken = retailerToken,
                brandToken = excludedProductBrandToken!!,
            )
        ) {
            return null
        }

        val restrictedTaxonomyTokens = restrictedAlcoholTaxonomyTypeFetcher.getRestrictedTaxonomyTypesForRetailer(
            retailerToken,
        )

        val viewedEntries = transactor.callReplicaReadOnly { session ->
            session.recentlyViewedProductTokens(
                retailerToken = retailerToken,
                lookBackStartAt = lookBackStartAt,
                excludedProductTokens = setOfNotNull(excludedProductToken),
                excludedTaxonomyTypeTokens = restrictedTaxonomyTokens,
                maxResults = numResults.toInt(),
            )
        }.associate { it.productToken to it.visitedAt }.entries

        return RecentlyViewedQueryResult(viewedEntries, restrictedTaxonomyTokens)
    }

    private data class RecentlyViewedQueryResult(
        val viewedEntries: Set<Map.Entry<Token<PRODUCT>, DateTime>>,
        val restrictedTaxonomyTokens: Set<Token<TAXONOMY_TYPE>>,
    )

    private data class RetailerRecentlyEngagedProductCacheKey(
        val retailerToken: Token<RETAILER>,
        val lookBackDays: Int,
        val maxResultsFromEachSource: Int,
    )
}
