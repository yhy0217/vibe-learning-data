package com.faire.layout.recommendations

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.CacheCompression
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.encode.CacheCompressionFormatId
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.proto.data.BrandFilter
import com.faire.proto.data.BrandFilterPurpose
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchFaireSourceProductsRequest.FaireSourceSurface
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.SearchRecommendedProductsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val RETRIEVAL_OVERFETCH_MULTIPLIER = 3

@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
class FaireSourceProductsService @Inject internal constructor(
    private val activeCartedProductTokensFetcher: ActiveCartedProductTokensFetcher,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
    private val searchRecommendedProductsClient: SearchRecommendedProductsClient,
) {
    private val rankedFaireSourceProductRecommendationsCache = redisOnlyCacheProvider
        .getRedisCache<RankedFaireSourceProductRecommendationsCacheKey, RankedFaireSourceProducts>(
            expireMillis = Duration.ofMinutes(10).toMillis(),
            cacheName = "FaireSourceProductRecommendationsCacheV4",
            valueTypeLiteral = typeLiteral<RankedFaireSourceProducts>(),
            compression = CacheCompression.Prefer(CacheCompressionFormatId.LZ4),
            productArea = ProductArea.FAIRE_SOURCE,
        )

    fun getRankedProducts(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        maxProducts: Int,
        productToken: Token<PRODUCT>?,
        requestId: String?,
        surface: FaireSourceSurface,
    ): List<RpcProduct> = getRankedProductsWithCandidateSet(
        retailerToken = retailerToken,
        brandToken = brandToken,
        maxProducts = maxProducts,
        productToken = productToken,
        requestId = requestId,
        surface = surface,
    ).rpcProducts

    fun getRankedProductsWithCandidateSet(
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
        maxProducts: Int,
        productToken: Token<PRODUCT>?,
        requestId: String?,
        surface: FaireSourceSurface,
    ): RankedFaireSourceProducts {
        val cacheKey = RankedFaireSourceProductRecommendationsCacheKey(
            retailerToken = retailerToken,
            brandToken = brandToken,
            productToken = productToken,
        )
        return rankedFaireSourceProductRecommendationsCache.get(cacheKey).value
            ?: fetchAndCacheFromSearch(
                cacheKey = cacheKey,
                maxProducts = maxProducts,
                requestId = requestId ?: ImpressionsRecorder.generateRequestId(),
                surface = surface,
            )
    }

    private fun fetchAndCacheFromSearch(
        cacheKey: RankedFaireSourceProductRecommendationsCacheKey,
        maxProducts: Int,
        requestId: String,
        surface: FaireSourceSurface,
    ): RankedFaireSourceProducts {
        val anchorProductTokens = cacheKey.productToken?.let { listOf(it.id) } ?: listOf()
        val cartedProductTokens = activeCartedProductTokensFetcher.getNonCheckedOutProductTokens(cacheKey.retailerToken)

        val response = try {
            searchRecommendedProductsClient.getFaireSourceRecommendations(
                retailerToken = cacheKey.retailerToken.id,
                surface = surface,
                anchorProductTokens = anchorProductTokens,
                requestId = requestId,
                maxNumResults = maxProducts * RETRIEVAL_OVERFETCH_MULTIPLIER,
                excludedProductTokens = cartedProductTokens.mapTo(mutableSetOf()) { it.id },
                brandFilter = BrandFilter(
                    brandToken = cacheKey.brandToken.id,
                    purpose = BrandFilterPurpose.BRAND_FILTER_EXCLUDE,
                ),
                productContainerDefinition = getProductContainerDefinition(surface),
            )
        } catch (_: Exception) {
            return RankedFaireSourceProducts(rpcProducts = listOf(), postSlottingCandidateSetId = null)
        }

        val rankedProducts = RankedFaireSourceProducts(
            rpcProducts = response.rpcProducts.filter { it.token != null },
            postSlottingCandidateSetId = response.postSlottingCandidateSetId,
        )

        rankedFaireSourceProductRecommendationsCache.set(cacheKey, rankedProducts)

        return rankedProducts
    }

    private fun getProductContainerDefinition(surface: FaireSourceSurface): ProductContainerDefinition? {
        val productSurfaceContainer = when (surface) {
            FaireSourceSurface.FAIRE_SOURCE_PDP_MINI_SHOP -> ProductSurfaceContainer.PRODUCT_PAGE_FAIRE_SOURCE_PRODUCT_GRID
            FaireSourceSurface.FAIRE_SOURCE_BRAND_PAGE_MINI_SHOP -> ProductSurfaceContainer.BRAND_PAGE_FAIRE_SOURCE_PRODUCT_GRID
            FaireSourceSurface.FAIRE_SOURCE_SURFACE_UNKNOWN,
            FaireSourceSurface.FAIRE_SOURCE_CART,
            FaireSourceSurface.FAIRE_SOURCE_ATC_MINI_SHOP,
            FaireSourceSurface.FAIRE_SOURCE_CART_EMAIL,
            FaireSourceSurface.FAIRE_SOURCE_CHECKOUT_INTERSTITIAL,
            FaireSourceSurface.FAIRE_SOURCE_POST_ATC_TOAST,
            -> return null
        }
        return ProductContainerDefinition(
            productSurfaceContainer = productSurfaceContainer,
            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
        )
    }
}

data class RankedFaireSourceProducts(
    val rpcProducts: List<RpcProduct>,
    val postSlottingCandidateSetId: String?,
)

private data class RankedFaireSourceProductRecommendationsCacheKey(
    val retailerToken: Token<RETAILER>,
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>?,
)
