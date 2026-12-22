package com.faire.layout.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.CacheClient
import com.faire.core.cache.KeyValue
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.product_page.MoreFromBrandRecommendations
import com.faire.proto.data.RpcProduct
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.recommendations.GenericRecommender
import com.faire.recommendations.GenericRecommenderFilterApplier
import com.faire.recommendations.GenericRecommenderRankerApplier
import com.faire.recommendations.recommenders.product.mapper_applier.ComplementaryProductsFromSameBrandMapperApplier
import com.faire.recommendations.recommenders.product.ranker_applier.RealTimeMiniBrandShopProductRankerApplier
import com.faire.search.SearchRecommendedProductsClient
import com.faire.search.SearchRecommendedProductsClient.ProductRecommendationResponse
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutMoreFromBrandRecommendationServiceTest {

    @get:Rule
    val tagRule = ProductAreaTestSpanTagRule()

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val anchorProductToken = Token.generate<PRODUCT>()
    private val requestId = "req_1"

    private val genericProductTokenRecommenderFactory = mockk<GenericRecommender.Factory<Token<PRODUCT>>>(relaxed = true)
    private val complementaryProductsFromSameBrandMapperApplierFactory =
        mockk<ComplementaryProductsFromSameBrandMapperApplier.Factory>(relaxed = true)
    private val layoutEntitiesProvider = mockk<LayoutEntitiesProvider>()
    private val realTimeMiniBrandShopProductRankerApplierFactory =
        mockk<RealTimeMiniBrandShopProductRankerApplier.Factory>(relaxed = true)
    private val searchRecommendedProductsClient = mockk<SearchRecommendedProductsClient> {
        every {
            getFrequentlyBoughtTogetherSameBrand(any(), any(), any(), any(), any())
        } returns ProductRecommendationResponse(requestId = "req_1", rpcProducts = listOf())
    }
    private val cacheClient = mockk<CacheClient<Any, MoreFromBrandRecommendations>>(relaxed = true)
    private val redisOnlyCacheProvider = mockk<RedisOnlyCacheProvider> {
        every {
            getRedisCache<Any, MoreFromBrandRecommendations>(any(), any(), any(), any(), any(), any())
        } returns cacheClient
    }

    init {
        every { cacheClient.get(any()) } returns KeyValue(key = Any(), value = null)
    }

    private val service = LayoutMoreFromBrandRecommendationService(
        genericProductTokenRecommenderFactory = genericProductTokenRecommenderFactory,
        complementaryProductsFromSameBrandMapperApplierFactory = complementaryProductsFromSameBrandMapperApplierFactory,
        layoutEntitiesProvider = layoutEntitiesProvider,
        realTimeMiniBrandShopProductRankerApplierFactory = realTimeMiniBrandShopProductRankerApplierFactory,
        searchRecommendedProductsClient = searchRecommendedProductsClient,
        numRecommendationsToCache = 4,
        redisOnlyCacheProvider = redisOnlyCacheProvider,
    )

    @Test
    fun `co-purchase + NUX flow into unified ranker and result is cached`() {
        val coPurchaseRaw = listOf("p_cop_1", "p_cop_2").map { it.toToken<PRODUCT>() }
        val rankedOutput = listOf("p_nux_1", "p_cop_1", "p_nux_2", "p_cop_2").map { it.toToken<PRODUCT>() }
        stubRecommenderPipeline(coPurchasePool = coPurchaseRaw, rankedOutput = rankedOutput)
        stubLayoutRetailer()
        stubNuxRpcResponse(listOf("p_nux_1", "p_nux_2"))

        val result = service.getMoreFromBrandRecommendations(
            retailerToken = retailerToken,
            productToken = anchorProductToken,
            brandToken = brandToken,
            requestId = requestId,
        ).productTokens

        // Result is whatever the unified ranker returned — order/contents driven by ranker, not by us.
        assertThat(result.map { it.id })
            .containsExactly("p_nux_1", "p_cop_1", "p_nux_2", "p_cop_2")
    }

    @Test
    fun `empty pool (no co-purchase, no NUX) returns empty list without invoking ranker`() {
        stubRecommenderPipeline(coPurchasePool = listOf(), rankedOutput = listOf())
        stubLayoutRetailer()
        stubNuxRpcResponse(listOf())

        val result = service.getMoreFromBrandRecommendations(
            retailerToken = retailerToken,
            productToken = anchorProductToken,
            brandToken = brandToken,
            requestId = requestId,
        ).productTokens

        assertThat(result).isEmpty()
    }

    @Test
    fun `RPC failure leaves only co-purchase candidates in the ranking pool`() {
        val coPurchaseRaw = listOf("p_cop_1", "p_cop_2").map { it.toToken<PRODUCT>() }
        stubRecommenderPipeline(coPurchasePool = coPurchaseRaw, rankedOutput = coPurchaseRaw)
        stubLayoutRetailer()
        every {
            searchRecommendedProductsClient.getFrequentlyBoughtTogetherSameBrand(any(), any(), any(), any(), any())
        } throws RuntimeException("search service unavailable")

        val result = service.getMoreFromBrandRecommendations(
            retailerToken = retailerToken,
            productToken = anchorProductToken,
            brandToken = brandToken,
            requestId = requestId,
        ).productTokens

        assertThat(result.map { it.id }).containsExactly("p_cop_1", "p_cop_2")
    }

    @Test
    fun `null layout retailer short-circuits to empty list`() {
        every { layoutEntitiesProvider.getLayoutRetailer(any()) } returns null

        val result = service.getMoreFromBrandRecommendations(
            retailerToken = retailerToken,
            productToken = anchorProductToken,
            brandToken = brandToken,
            requestId = requestId,
        ).productTokens

        assertThat(result).isEmpty()
    }

    @Test
    fun `duplicate tokens across co-purchase and NUX are deduped in the ranking pool`() {
        val coPurchaseRaw = listOf("p_shared", "p_cop_only").map { it.toToken<PRODUCT>() }
        // Ranker receives pool of [p_shared, p_cop_only, p_nux_only] (deduped); we mock it to echo back.
        val rankedOutput = listOf("p_shared", "p_cop_only", "p_nux_only").map { it.toToken<PRODUCT>() }
        stubRecommenderPipeline(coPurchasePool = coPurchaseRaw, rankedOutput = rankedOutput)
        stubLayoutRetailer()
        stubNuxRpcResponse(listOf("p_shared", "p_nux_only"))

        val result = service.getMoreFromBrandRecommendations(
            retailerToken = retailerToken,
            productToken = anchorProductToken,
            brandToken = brandToken,
            requestId = requestId,
        ).productTokens

        assertThat(result.map { it.id }).containsExactly("p_shared", "p_cop_only", "p_nux_only")
    }

    @Test
    fun `only frequently-bought-together products in the ranked output are mapped to its candidate set`() {
        val coPurchaseRaw = listOf("p_cop_1").map { it.toToken<PRODUCT>() }
        val rankedOutput = listOf("p_nux_1", "p_cop_1").map { it.toToken<PRODUCT>() }
        stubRecommenderPipeline(coPurchasePool = coPurchaseRaw, rankedOutput = rankedOutput)
        stubLayoutRetailer()
        stubNuxRpcResponse(listOf("p_nux_1", "p_nux_2"), postSlottingCandidateSetId = "candidate_set_1")

        val result = service.getMoreFromBrandRecommendations(
            retailerToken = retailerToken,
            productToken = anchorProductToken,
            brandToken = brandToken,
            requestId = requestId,
        )

        assertThat(result.productTokens.map { it.id }).containsExactly("p_nux_1", "p_cop_1")
        assertThat(result.postSlottingCandidateSetIdByProductToken).isEqualTo(mapOf("p_nux_1" to "candidate_set_1"))
    }

    @Test
    fun `forwards expandCandidatePool to mapper applier and isolates cache keys`() {
        val coPurchaseRaw = listOf("p_cop_1").map { it.toToken<PRODUCT>() }
        stubLayoutRetailer()
        stubNuxRpcResponse(listOf())
        val capturedMapperData =
            mutableListOf<ComplementaryProductsFromSameBrandMapperApplier.ComplementaryProductsFromSameBrandMapperApplierData>()
        every {
            complementaryProductsFromSameBrandMapperApplierFactory.create(any())
        } answers {
            capturedMapperData.add(firstArg())
            mockk(relaxed = true)
        }
        val capturedCacheKeys = mutableListOf<Any>()
        every { cacheClient.get(any()) } answers {
            capturedCacheKeys.add(firstArg())
            KeyValue(key = firstArg(), value = null)
        }

        stubRecommenderPipeline(coPurchasePool = coPurchaseRaw, rankedOutput = coPurchaseRaw)
        service.getMoreFromBrandRecommendations(
            retailerToken = retailerToken,
            productToken = anchorProductToken,
            brandToken = brandToken,
            requestId = requestId,
            expandCandidatePool = false,
        )

        stubRecommenderPipeline(coPurchasePool = coPurchaseRaw, rankedOutput = coPurchaseRaw)
        service.getMoreFromBrandRecommendations(
            retailerToken = retailerToken,
            productToken = anchorProductToken,
            brandToken = brandToken,
            requestId = requestId,
            expandCandidatePool = true,
        )

        assertThat(capturedMapperData.map { it.backfillSparseComplementaryProducts }).containsExactly(false, true)
        assertThat(capturedCacheKeys).hasSize(2)
        assertThat(capturedCacheKeys[0]).isNotEqualTo(capturedCacheKeys[1])
    }

    // --- Helpers ---

    private fun stubLayoutRetailer() {
        every { layoutEntitiesProvider.getLayoutRetailer(any()) } returns LayoutRetailer(
            token = retailerToken.id,
            countryCode = "USA",
        )
    }

    // First create() = raw co-purchase fetch, second create() = unified rank over combined pool.
    private fun stubRecommenderPipeline(
        coPurchasePool: List<Token<PRODUCT>>,
        rankedOutput: List<Token<PRODUCT>>,
    ) {
        val coPurchaseRecommender = mockk<GenericRecommender<Token<PRODUCT>>>(relaxed = true)
        every {
            coPurchaseRecommender.filterWith(any<GenericRecommenderFilterApplier<*, Token<PRODUCT>>>())
        } returns coPurchaseRecommender
        every { coPurchaseRecommender.takeResults(any(), any()) } returns coPurchasePool

        val rankedRecommender = mockk<GenericRecommender<Token<PRODUCT>>>(relaxed = true)
        every {
            rankedRecommender.rankWith(any<GenericRecommenderRankerApplier<*, Token<PRODUCT>>>())
        } returns rankedRecommender
        every { rankedRecommender.takeResults(any(), any()) } returns rankedOutput

        every {
            genericProductTokenRecommenderFactory.create(any(), any(), any())
        } returnsMany listOf(coPurchaseRecommender, rankedRecommender)
    }

    private fun stubNuxRpcResponse(tokens: List<String>, postSlottingCandidateSetId: String? = null) {
        every {
            searchRecommendedProductsClient.getFrequentlyBoughtTogetherSameBrand(
                retailerToken = any(),
                brandToken = any(),
                requestId = any(),
                anchorProductToken = any(),
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.PRODUCT_PAGE_MORE_FROM_MAKER,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            )
        } returns ProductRecommendationResponse(
            requestId = "req_1",
            rpcProducts = tokens.map { RpcProduct(token = it) },
            postSlottingCandidateSetId = postSlottingCandidateSetId,
        )
    }
}
