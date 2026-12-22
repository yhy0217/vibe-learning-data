package com.faire.layout

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.flattenRoundRobin
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.LoadingCacheClient
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.executors.parallelMapNotNull
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.product.ProductRecommendationHelper
import com.faire.product.metrics.SimilarProductsFromOtherBrandsHomepageMetric
import com.faire.product.metrics.SimilarProductsFromOtherBrandsLabelScope
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.Product
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.recommendations.GenericRecommender
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.recommendations.recommenders.product.fetcher.RecentlyEngagedProductFetcher
import com.faire.recommendations.recommenders.product.filter_applier.DistinctByTaxonomyProductFilterApplier
import com.faire.retailers.pre_signup_activities.RetailerPreSignUpActivity
import com.faire.search.RecommendationSetting.HOMEPAGE_PRODUCT_CONSOLIDATED_RANKER_OFFLINE_MAX_NUMBER
import com.faire.settings.Settings
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import java.time.Duration
import java.util.concurrent.ExecutorService

private const val ENGAGED_PRODUCTS_LOOK_BACK_DAYS = 14
private const val MAX_RECENTLY_ENGAGED_PRODUCTS_PRE_FILTER = 15
private const val MAX_RECENTLY_ENGAGED_PRODUCTS = 5
private const val MAX_CANDIDATE_PRODUCTS_TO_TAKE = 10
private const val REDUCED_MAX_SIMILAR_PRODUCTS_PER_SOURCE = 20

/**
 * Helper for producing "Products You May Like" carousel layout elements. Used when reading from
 * Dynamo returns no data (e.g. for cart). Produces a single [LayoutElement] with
 * [OnClickEventNames.PRODUCTS_YOU_MAY_LIKE].
 */
@Singleton
class ProductsYouMayLikeHelper @Inject internal constructor(
    private val layoutElementTranslator: LayoutElementTranslator,
    private val productRecommendationHelper: ProductRecommendationHelper,
    private val settings: Settings,
    private val genericProductRecommender: GenericRecommender.Factory<Token<PRODUCT>>,
    private val recentlyEngagedProductFetcherFactory: RecentlyEngagedProductFetcher.Factory,
    private val distinctByTaxonomyProductFilterApplierFactory: DistinctByTaxonomyProductFilterApplier.Factory,
    @Named("products-you-may-like-knn-executor")
    private val productsYouMayLikeKnnExecutor: ExecutorService,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
) {
    private data class SimilarProductsWithMultimodalKnnCacheKey(
        val sourceProductToken: Token<PRODUCT>,
        val retailerToken: Token<RETAILER>,
        val maxNumSimilarProducts: Int,
        val maxProductsFromSameBrand: Int,
        val shouldApplyFallback: Boolean,
    )

    private val similarProductsWithMultimodalKnnCache: LoadingCacheClient<SimilarProductsWithMultimodalKnnCacheKey, List<Product>> =
        redisOnlyCacheProvider.getRedisLoadingCache(
            cacheName = "PYML.similarKnnV1",
            expireAfter = Duration.ofMinutes(10L),
            valueTypeLiteral = object : TypeLiteral<List<Product>>() {},
            loader = ::loadSimilarProductsWithMultimodalKnn,
            cacheSerializationPerformance = CacheSerializationPerformance.V2,
            productArea = ProductArea.CART_RECOMMENDATIONS,
        )

    /**
     * Returns a single "Products You May Like" carousel [LayoutElement], or null if not enough
     * similar products or retailer has no owner.
     */
    fun getProductsYouMayLikeElements(
        retailerToken: Token<RETAILER>,
        retailer: LayoutRetailer,
        retailerPreSignUpActivity: RetailerPreSignUpActivity?,
    ): LayoutElement? {
        val productTokens = getProductsYouMayLikeProductTokens(
            retailerToken = retailerToken,
            retailer = retailer,
            retailerPreSignUpActivity = retailerPreSignUpActivity,
        ) ?: return null

        return LayoutElement(
            mainText = getProductsYouMayLikeMainText(),
            retailerIdentifier = retailerToken.id,
            type = LayoutElement.Type.PRODUCT_TILE_CAROUSEL,
            onClickEventName = OnClickEventNames.CART_PAGE_PRODUCTS_YOU_MAY_LIKE,
            tokens = productTokens.map { it.id },
            loggingData = ComponentLoggingData(
                componentContainerDefinition = ComponentContainerDefinition(
                    productContainerDefinition = ProductContainerDefinition(
                        productSurfaceContainer = ProductSurfaceContainer.CART_PRODUCTS_YOU_MAY_LIKE,
                        productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                    ),
                ),
            ),
        )
    }

    fun getProductsYouMayLikeProductTokens(
        retailerToken: Token<RETAILER>,
        retailer: LayoutRetailer,
        retailerPreSignUpActivity: RetailerPreSignUpActivity?,
    ): List<Token<PRODUCT>>? {
        if (retailer.ownerUserToken == null) return null
        val recommenderRetailer = RecommenderRetailer.fromLayoutRetailer(retailer)

        val maxProductsFromSameBrand = settings.get(LayoutSetting.SIMILAR_PRODUCTS_MAX_PRODUCTS_FROM_SAME_BRAND)
        val maxSimilarProducts = settings.get(HOMEPAGE_PRODUCT_CONSOLIDATED_RANKER_OFFLINE_MAX_NUMBER)
        val shouldUseMultimodalKnnCache =
            settings.get(retailerToken, LayoutSetting.ENABLE_PRODUCTS_YOU_MAY_LIKE_MULTIMODAL_KNN_CACHE_260527)

        val sourceProductTokens = genericProductRecommender
            .create(retailer = recommenderRetailer, sourceName = javaClass.simpleName)
            .getFromDataSources(
                listOf(
                    recentlyEngagedProductFetcherFactory.create(
                        audience = recommenderRetailer,
                        data = RecentlyEngagedProductFetcher.RecentlyEngagedProductFetcherData(
                            lookBackDays = ENGAGED_PRODUCTS_LOOK_BACK_DAYS,
                            maxResultsFromEachSource = MAX_CANDIDATE_PRODUCTS_TO_TAKE,
                            retailerPreSignUpActivity = retailerPreSignUpActivity,
                            maxProducts = MAX_RECENTLY_ENGAGED_PRODUCTS_PRE_FILTER,
                        ),
                    ),
                ),
            )
            .filterWith(
                distinctByTaxonomyProductFilterApplierFactory.create(
                    audience = Unit,
                    data = DistinctByTaxonomyProductFilterApplier.DistinctByTaxonomyProductFilterApplierData(
                        maxProducts = MAX_RECENTLY_ENGAGED_PRODUCTS,
                    ),
                ),
            )
            .takeResults(maxResult = MAX_RECENTLY_ENGAGED_PRODUCTS) ?: return null

        val isReducedFetch = settings.getAndRecordAssignment(
            retailerToken,
            LayoutSetting.PYML_REDUCED_SIMILAR_PRODUCTS_FETCH_XP_261125,
        )
        val maxSimilarProductsPerSource =
            if (isReducedFetch) REDUCED_MAX_SIMILAR_PRODUCTS_PER_SOURCE else maxSimilarProducts
        val cacheKeys = sourceProductTokens.map { sourceProductToken ->
            SimilarProductsWithMultimodalKnnCacheKey(
                sourceProductToken = sourceProductToken,
                retailerToken = retailerToken,
                maxNumSimilarProducts = maxSimilarProductsPerSource,
                maxProductsFromSameBrand = maxProductsFromSameBrand,
                shouldApplyFallback = !isReducedFetch,
            )
        }
        val similarProductLists = getSimilarProductLists(cacheKeys, shouldUseMultimodalKnnCache)
            .takeUnless { lists -> isReducedFetch && lists.all { it.isEmpty() } }
            ?: getSimilarProductLists(
                cacheKeys = cacheKeys.map { it.copy(shouldApplyFallback = true) },
                shouldUseMultimodalKnnCache = shouldUseMultimodalKnnCache,
            )
        val nonDedupedProducts = similarProductLists.flattenRoundRobin()
        val rawSimilarProducts = nonDedupedProducts.distinctBy { it.token }.take(maxSimilarProducts)
        SimilarProductsFromOtherBrandsHomepageMetric.increment(
            SimilarProductsFromOtherBrandsLabelScope.Labels.SIMILAR_PRODUCT_COUNT withValue nonDedupedProducts.size,
            SimilarProductsFromOtherBrandsLabelScope.Labels.MAX_NUM_SIMILAR_PRODUCT withValue maxSimilarProducts,
            SimilarProductsFromOtherBrandsLabelScope.Labels.UNIQUE_COUNT withValue rawSimilarProducts.size,
        )

        if (rawSimilarProducts.size < MIN_SIMILAR_PRODUCTS) return null

        return rawSimilarProducts.mapNotNull { it.token?.toToken<PRODUCT>() }
    }

    fun getProductsYouMayLikeMainText(): String = layoutElementTranslator.get("layout.products_you_may_like.main")

    private fun getSimilarProductLists(
        cacheKeys: List<SimilarProductsWithMultimodalKnnCacheKey>,
        shouldUseMultimodalKnnCache: Boolean,
    ): List<List<Product>> = productsYouMayLikeKnnExecutor.parallelMapNotNull(
        input = cacheKeys,
        exceptionHandler = { exception, _ -> throw exception },
    ) { cacheKey ->
        if (shouldUseMultimodalKnnCache) {
            similarProductsWithMultimodalKnnCache.get(cacheKey)
        } else {
            getSimilarProductsWithMultimodalKnn(cacheKey)
        }
    }

    private fun loadSimilarProductsWithMultimodalKnn(
        cacheKeys: Set<SimilarProductsWithMultimodalKnnCacheKey>,
    ): Map<SimilarProductsWithMultimodalKnnCacheKey, List<Product>> {
        return cacheKeys.associateWith(::getSimilarProductsWithMultimodalKnn)
    }

    private fun getSimilarProductsWithMultimodalKnn(
        cacheKey: SimilarProductsWithMultimodalKnnCacheKey,
    ): List<Product> {
        return productRecommendationHelper.getSimilarProductsWithMultimodalImageKNN(
            productToken = cacheKey.sourceProductToken.id,
            maxNumSimilarProducts = cacheKey.maxNumSimilarProducts,
            shouldFilterOffensiveProducts = true,
            shouldApplyFallback = cacheKey.shouldApplyFallback,
            requestId = ImpressionsRecorder.generateRequestId(),
            retailerToken = cacheKey.retailerToken,
            maxProductsFromSameBrand = cacheKey.maxProductsFromSameBrand,
            sourceName = javaClass.simpleName,
            page = SimilarProductsFromOtherBrandsLabelScope.Page.CART,
        ) ?: listOf()
    }

    companion object {
        /** Minimum similar products required to show a PYML carousel. */
        const val MIN_SIMILAR_PRODUCTS = 5
    }
}
