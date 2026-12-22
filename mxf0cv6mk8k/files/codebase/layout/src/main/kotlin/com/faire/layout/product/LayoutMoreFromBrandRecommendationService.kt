package com.faire.layout.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.CacheCompression
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.encode.CacheCompressionFormatId
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.product_page.MoreFromBrandRecommendationService
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.MORE_FROM_BRAND_RECOMMENDATIONS_SOURCE
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.RETRIEVAL_EXTRA_RESULTS_BUFFER
import com.faire.layout.product_page.MoreFromBrandRecommendations
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.recommendations.GenericRecommender
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.recommendations.recommenders.product.mapper_applier.ComplementaryProductsFromSameBrandMapperApplier
import com.faire.recommendations.recommenders.product.mapper_applier.ComplementaryProductsFromSameBrandMapperApplier.ComplementaryProductsFromSameBrandMapperApplierData
import com.faire.recommendations.recommenders.product.ranker_applier.RealTimeMiniBrandShopProductRankerApplier
import com.faire.search.SearchRecommendedProductsClient
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE)

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class LayoutMoreFromBrandRecommendationService @Inject constructor(
    private val genericProductTokenRecommenderFactory: GenericRecommender.Factory<Token<PRODUCT>>,
    private val complementaryProductsFromSameBrandMapperApplierFactory:
    ComplementaryProductsFromSameBrandMapperApplier.Factory,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val realTimeMiniBrandShopProductRankerApplierFactory: RealTimeMiniBrandShopProductRankerApplier.Factory,
    private val searchRecommendedProductsClient: SearchRecommendedProductsClient,
    @Named("more_from_brand_recommendations_to_cache") private val numRecommendationsToCache: Int,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) : MoreFromBrandRecommendationService {
    private val rankedMoreFromBrandRecommendationsCache = redisOnlyCacheProvider
        .getRedisCache<RankedMoreFromBrandRecommendationsCacheKey, MoreFromBrandRecommendations>(
            expireMillis = Duration.ofMinutes(10).toMillis(),
            cacheName = "RankedMoreFromBrandRecommendationsCacheV2",
            valueTypeLiteral = typeLiteral<MoreFromBrandRecommendations>(),
            compression = CacheCompression.Prefer(CacheCompressionFormatId.LZ4),
            productArea = ProductArea.PRODUCT_PAGE,
        )

    override fun getMoreFromBrandRecommendations(
        retailerToken: Token<RETAILER>,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        requestId: String,
        expandCandidatePool: Boolean,
    ): MoreFromBrandRecommendations {
        val cacheKey = RankedMoreFromBrandRecommendationsCacheKey(
            retailerToken = retailerToken,
            productToken = productToken,
            brandToken = brandToken,
            expandCandidatePool = expandCandidatePool,
        )
        return rankedMoreFromBrandRecommendationsCache.get(cacheKey).value
            ?: fetchAndCacheRankedProductRecommendations(
                cacheKey = cacheKey,
                requestId = requestId,
            )
    }

    private fun fetchAndCacheRankedProductRecommendations(
        cacheKey: RankedMoreFromBrandRecommendationsCacheKey,
        requestId: String,
    ): MoreFromBrandRecommendations {
        val recommenderRetailer = layoutEntitiesProvider.getLayoutRetailer(cacheKey.retailerToken)
            ?.let { RecommenderRetailer.fromLayoutRetailer(it) }
            ?: return MoreFromBrandRecommendations(productTokens = listOf(), postSlottingCandidateSetIdByProductToken = mapOf())

        val coPurchaseCandidates = genericProductTokenRecommenderFactory.create(
            retailer = recommenderRetailer,
            sourceName = MORE_FROM_BRAND_RECOMMENDATIONS_SOURCE,
            initialEntities = listOf(cacheKey.productToken),
        ).filterWith(
            complementaryProductsFromSameBrandMapperApplierFactory.create(
                data = ComplementaryProductsFromSameBrandMapperApplierData(
                    sourceName = MORE_FROM_BRAND_RECOMMENDATIONS_SOURCE,
                    retailer = recommenderRetailer,
                    brandToken = cacheKey.brandToken,
                    requestId = requestId,
                    backfillSparseComplementaryProducts = cacheKey.expandCandidatePool,
                ),
            ),
        ).takeResults(maxResult = numRecommendationsToCache + RETRIEVAL_EXTRA_RESULTS_BUFFER) ?: listOf()

        // NUX eligibility + experiment gating happens server-side in the FBT RPC.
        val nuxCandidates = fetchNuxCandidates(
            retailerToken = cacheKey.retailerToken,
            brandToken = cacheKey.brandToken,
            anchorProductToken = cacheKey.productToken,
            requestId = requestId,
        )

        // Unified rank pass over the combined pool so NUX and co-purchase compete on the same scale.
        val combinedPool = (coPurchaseCandidates + nuxCandidates.productTokens).distinct()
        val rankedTokens = if (combinedPool.isEmpty()) {
            listOf()
        } else {
            genericProductTokenRecommenderFactory.create(
                retailer = recommenderRetailer,
                sourceName = MORE_FROM_BRAND_RECOMMENDATIONS_SOURCE,
                initialEntities = combinedPool,
            ).rankWith(
                realTimeMiniBrandShopProductRankerApplierFactory.create(
                    audience = Unit,
                    data = RealTimeMiniBrandShopProductRankerApplier.RealTimeMiniBrandShopProductRankerApplierData(
                        sourceProductToken = cacheKey.productToken,
                        requestId = requestId,
                        maxResultsToTake = numRecommendationsToCache,
                    ),
                ),
            ).takeResults(maxResult = numRecommendationsToCache) ?: listOf()
        }

        val nuxProductTokens = nuxCandidates.productTokens.toSet()
        val recommendations = MoreFromBrandRecommendations(
            productTokens = rankedTokens,
            postSlottingCandidateSetIdByProductToken = nuxCandidates.postSlottingCandidateSetId
                ?.let { candidateSetId ->
                    rankedTokens.filter { it in nuxProductTokens }.associate { it.id to candidateSetId }
                }
                .orEmpty(),
        )
        rankedMoreFromBrandRecommendationsCache.set(cacheKey, recommendations)

        return recommendations
    }

    private fun fetchNuxCandidates(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        anchorProductToken: Token<PRODUCT>,
        requestId: String,
    ): NuxCandidates {
        return try {
            val response = searchRecommendedProductsClient.getFrequentlyBoughtTogetherSameBrand(
                retailerToken = retailerToken.id,
                brandToken = brandToken.id,
                requestId = requestId,
                anchorProductToken = anchorProductToken.id,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.PRODUCT_PAGE_MORE_FROM_MAKER,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )

            NuxCandidates(
                productTokens = response.rpcProducts.mapNotNull { it.token?.toToken<PRODUCT>() },
                postSlottingCandidateSetId = response.postSlottingCandidateSetId,
            )
        } catch (e: Exception) {
            logger.warn(
                e,
                "Failed to fetch NUX FBT candidates",
                mapOf(
                    "retailerToken" to retailerToken.id,
                    "brandToken" to brandToken.id,
                    "anchorProductToken" to anchorProductToken.id,
                ),
            )
            NuxCandidates(productTokens = listOf(), postSlottingCandidateSetId = null)
        }
    }

    private data class NuxCandidates(
        val productTokens: List<Token<PRODUCT>>,
        val postSlottingCandidateSetId: String?,
    )
}

private data class RankedMoreFromBrandRecommendationsCacheKey(
    val retailerToken: Token<RETAILER>,
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val expandCandidatePool: Boolean,
)
