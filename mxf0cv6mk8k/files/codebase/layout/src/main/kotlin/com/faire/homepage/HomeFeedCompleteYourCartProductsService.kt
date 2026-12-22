package com.faire.homepage

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.getDateTime
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.executors.FaireExecutors
import com.faire.core.executors.parallelMapNotNull
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.inference.features.NonFeatureTypes
import com.faire.inference.features.StreamingFeatureStore
import com.faire.layout.LayoutEntitiesProvider
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchRecommendedProductsRequest.ProductRecommendationSurface.HOME_FEED_MORE_FROM_BRAND
import com.faire.proto.inference.streaming.StreamingBrandCartData
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.search.SearchRecommendedProductsClient
import com.faire.search.SearchRecommendedProductsClient.ProductRecommendationResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.ExecutorService

private val logger = Logger.getLogger(ProductArea.LOGGED_IN_HOMEPAGE)

private const val MAX_RECENT_BRAND_CARTS = 20
private const val NUM_TARGET_BRANDS = 4
private const val MORE_FROM_BRAND_EXECUTOR_NAME = "complete-your-cart-more-from-brand"

private const val MAX_PRODUCTS_PER_BRAND_TO_FETCH = 10

@Singleton
internal class HomeFeedCompleteYourCartProductsService @Inject constructor(
    private val streamingFeatureStore: StreamingFeatureStore,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val searchRecommendedProductsClient: SearchRecommendedProductsClient,
    private val faireExecutors: FaireExecutors,
    private val env: Env,
) {
    private val moreFromBrandExecutor: ExecutorService by lazy {
        if (env.isTest) {
            faireExecutors.newDirectExecutorService(MORE_FROM_BRAND_EXECUTOR_NAME)
        } else {
            faireExecutors.newVirtualThreadPerTaskExecutor(MORE_FROM_BRAND_EXECUTOR_NAME)
        }
    }

    fun getTargetBrandCartedProductsForRetailer(
        retailerToken: Token<RETAILER>,
    ): Map<Token<BRAND>, List<Token<PRODUCT>>> {
        // Step 1: Look up the retailer's active cart; nothing to recommend without one.
        val activeCartToken = layoutEntitiesProvider.getLayoutRetailer(retailerToken)?.activeCartToken
            ?: return mapOf()

        // Step 2: Fetch the retailer's recent brand-cart activity from the streaming feature store.
        val brandCartData = streamingFeatureStore.getNonFeature(
            nonFeatureType = NonFeatureTypes.BrandsInCarts,
            identifier = retailerToken.id,
        )

        // Step 3: Resolve the candidate brands to recommend from that recent activity.
        val candidateBrandTokens = resolveCandidateBrandTokens(
            activeCartToken = activeCartToken,
            brandCartData = brandCartData,
        ) ?: return mapOf()

        // Step 4: Look up the retailer's carted products for those candidate brands from the
        // streaming feature store.
        val productTokensByBrand = resolveProductTokensByBrand(
            retailerToken = retailerToken,
            candidateBrandTokens = candidateBrandTokens.toSet(),
        )

        // Step 5: Drop candidates with no carted products before randomly selecting the target
        // brands, so we maximize the chance of returning NUM_TARGET_BRANDS.
        return candidateBrandTokens
            .mapNotNull { brandToken ->
                productTokensByBrand[brandToken]?.takeIf { it.isNotEmpty() }?.let { brandToken to it }
            }
            .shuffled()
            .take(NUM_TARGET_BRANDS)
            .toMap()
    }

    fun getMoreFromBrandProductsForRetailer(
        retailerToken: Token<RETAILER>,
        requestId: String,
        targetBrandCartedProducts: Map<Token<BRAND>, List<Token<PRODUCT>>>,
        productContainerDefinition: ProductContainerDefinition,
    ): Map<Token<BRAND>, List<RpcProduct>> {
        return fetchMoreFromBrandResponses(
            retailerToken = retailerToken,
            requestId = requestId,
            targetBrandCartedProducts = targetBrandCartedProducts,
            productContainerDefinition = productContainerDefinition,
        ).mapValues { (_, response) -> response.rpcProducts }
    }

    private fun fetchMoreFromBrandResponses(
        retailerToken: Token<RETAILER>,
        requestId: String,
        targetBrandCartedProducts: Map<Token<BRAND>, List<Token<PRODUCT>>>,
        productContainerDefinition: ProductContainerDefinition,
    ): Map<Token<BRAND>, ProductRecommendationResponse> {
        return moreFromBrandExecutor.parallelMapNotNull(
            targetBrandCartedProducts.entries,
            exceptionHandler = { e, (brandToken, _) ->
                logger.warn(
                    e,
                    "Failed to fetch more from brand products for Complete Your Cart carousel",
                    mapOf(
                        "retailerToken" to retailerToken.id,
                        "brandToken" to brandToken.id,
                        "requestId" to requestId,
                    ),
                )
            },
        ) { (brandToken, cartedProductTokens) ->
            brandToken to searchRecommendedProductsClient.getMoreFromBrandProducts(
                retailerToken = retailerToken.id,
                brandToken = brandToken.id,
                anchorProductTokens = cartedProductTokens.map { it.id },
                requestId = requestId,
                maxNumResults = MAX_PRODUCTS_PER_BRAND_TO_FETCH,
                surface = HOME_FEED_MORE_FROM_BRAND,
                productContainerDefinition = productContainerDefinition,
            )
        }.toMap()
    }

    private fun resolveCandidateBrandTokens(
        activeCartToken: String?,
        brandCartData: StreamingBrandCartData?,
    ): List<Token<BRAND>>? {
        if (activeCartToken == null || brandCartData == null) return null

        return brandCartData.streamingBrandCarts
            .mapNotNull { it.brandCartForStreamingBrandCart }
            .filter { it.cartToken == activeCartToken }
            .groupBy { it.brandToken }
            .values
            .map { brandCarts -> brandCarts.maxBy { it.brandCartVersion ?: 0L } }
            .filter { it.activeInCartWithPositiveQuantityItem == true }
            .sortedByDescending { it.lastItemAddedAt?.getDateTime() }
            .mapNotNull { it.brandToken }
            .take(MAX_RECENT_BRAND_CARTS)
            .map { it.toToken<BRAND>() }
            .ifEmpty { null }
    }

    private fun resolveProductTokensByBrand(
        retailerToken: Token<RETAILER>,
        candidateBrandTokens: Set<Token<BRAND>>,
    ): Map<Token<BRAND>, List<Token<PRODUCT>>> {
        val cartedProducts = streamingFeatureStore.getNonFeature(
            nonFeatureType = NonFeatureTypes.CartedProducts,
            identifier = retailerToken.id,
        )?.cartedProducts ?: return mapOf()

        return cartedProducts
            .map { it.product }
            .filter { !it.isCheckedOut }
            // Only keep items with a known positive quantity; drop removed (<= 0) and unknown-quantity records.
            .filter { (it.quantity ?: 0L) > 0 }
            .mapNotNull { product ->
                val brandToken = product.brandToken?.toToken<BRAND>()?.takeIf { it in candidateBrandTokens }
                    ?: return@mapNotNull null
                brandToken to product.productToken.toToken<PRODUCT>()
            }
            .groupBy(keySelector = { it.first }, valueTransform = { it.second })
            .mapValues { (_, productTokens) -> productTokens.distinct() }
    }
}
